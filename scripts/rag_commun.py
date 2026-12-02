"""Briques communes du RAG local : réglages, appels à Ollama, index SQLite, recherche et réponse.

Tout est local : Ollama sur 127.0.0.1, un fichier SQLite par (source, modèle d'embeddings) dans index/.
Dépendances : PyMuPDF (indexation), numpy, et la bibliothèque standard.
"""

import difflib
import json
import re
import sqlite3
import time
import urllib.request
from pathlib import Path

import numpy as np

RACINE = Path(__file__).resolve().parent.parent
DOSSIER_COURS = RACINE / "cours"
DOSSIER_INDEX = RACINE / "index"
OLLAMA = "http://127.0.0.1:11434"

# Modèles d'embeddings : le texte à mettre devant une QUESTION (les passages, eux, sont envoyés tels quels).
MODELES_EMBEDDING = {
    "bge-m3": "",
    "qwen3-embedding:0.6b": (
        "Instruct: Given a question about an avionics course written in French, "
        "retrieve the course passages that answer it\nQuery:"
    ),
}
EMBEDDING_PAR_DEFAUT = "bge-m3"
LLM_PAR_DEFAUT = "gemma4:26b-a4b-it-q4_K_M"  # choisi par l'utilisateur le 22/10/2026 après le comparatif

NB_EXTRAITS = 8     # passages trouvés par la recherche (avant ajout des pages voisines)
# « sens » (embeddings seuls) a fait mieux que « hybride » (sens + mots-clés) sur les 16 questions de test
# (mesuré sur un corpus de test privé). À revérifier si le corpus change.
MODE_RECHERCHE = "sens"
# Pour les 3 meilleurs extraits, on ajoute aussi les pages juste avant et juste après, sans dépasser 12 extraits.
# Sur les 10 questions du comparatif : 31/37 pages utiles dans le contexte, contre 23/37 avec 6 extraits seuls
# et 29/37 avec 10 extraits seuls, pour ~2400 tokens de contexte.
VOISINS_PREMIERS = 3
VOISINS_MAXIMUM = 12
NUM_CTX = 8192      # taille de contexte demandée à Ollama
TEMPERATURE = 0.2   # faible : on veut des réponses factuelles et reproductibles

# v1 (22/10, 1er comparatif) : extraits numérotés « [Extrait 1] » → Gemma citait « [Extrait 4] » sans fichier ni page ;
# question à prémisse fausse → les 3 modèles commençaient par « Je ne sais pas » ; formules en LaTeX ($U_e$).
# v2 : chaque extrait porte son étiquette SOURCE à recopier telle quelle, règle prémisse fausse, pas de LaTeX.
VERSION_PROMPT = "v2 (étiquettes SOURCE, prémisse fausse, sans LaTeX)"

REGLE_CITATION = ("Cite tes sources : après chaque information, recopie entre crochets l'étiquette SOURCE de "
                  "l'extrait utilisé, exactement comme elle est écrite, par exemple [Filtrage suite.pdf, p. 7]. "
                  "Ne cite jamais un numéro d'extrait.")
REGLE_FORMULES = ("N'utilise pas de LaTeX ni de signes $ : écris les formules en texte simple, "
                  "par exemple Vs = ±Vcc, ε = E − S, 2^n − 1.")

PROMPT_SYSTEME = f"""Tu es un assistant de révision pour un technicien avionique qui prépare la licence EASA Part-66 B2.
Règles impératives :
1. Réponds toujours en français.
2. Appuie-toi UNIQUEMENT sur les extraits de cours fournis. N'ajoute aucune connaissance extérieure, même si tu la crois juste.
3. {REGLE_CITATION}
4. Si la question contient une affirmation que les extraits contredisent, commence par corriger cette affirmation en citant la source, puis réponds à partir des extraits. Dans ce cas, ne dis pas « je ne sais pas ».
5. Si les extraits ne permettent pas du tout de répondre, réponds seulement : « Je ne sais pas : ce point ne figure pas dans les extraits du cours. »
6. Si les extraits ne répondent qu'en partie, donne ce qu'ils contiennent, puis précise ce qui manque.
7. {REGLE_FORMULES}
Sois clair et structuré, sans phrases inutiles."""

PROMPT_CORRECTION = f"""Tu es un correcteur pour la licence EASA Part-66 B2. On te donne des extraits de cours, une question et la réponse rédigée par un élève.
Règles impératives :
1. Réponds toujours en français.
2. Juge la réponse UNIQUEMENT par rapport aux extraits de cours fournis. N'utilise aucune connaissance extérieure.
3. Organise ta correction en trois parties, dans cet ordre :
   - Points justes : ce que l'élève a dit correctement.
   - Erreurs : chaque affirmation de l'élève qui contredit les extraits, avec la correction.
   - Points manquants : les points importants des extraits qui répondent à la question et que l'élève n'a pas cités.
4. Pour chaque point, {REGLE_CITATION[0].lower() + REGLE_CITATION[1:]}
5. Si les extraits ne permettent pas de juger une affirmation, dis-le au lieu de trancher.
6. {REGLE_FORMULES}
Termine par un bilan d'une ou deux phrases."""


# --- Ollama -------------------------------------------------------------------------------------

def appeler(chemin, donnees, timeout=900):
    req = urllib.request.Request(
        OLLAMA + chemin, data=json.dumps(donnees).encode(), headers={"Content-Type": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read())


def appeler_get(chemin):
    with urllib.request.urlopen(OLLAMA + chemin, timeout=30) as r:
        return json.loads(r.read())


def decharger_embedding(modele):
    appeler("/api/embed", {"model": modele, "input": [], "keep_alive": 0})


def embeddings(modele, textes, sur_cpu=False):
    """Renvoie une matrice (nb_textes × dimensions) de vecteurs normalisés.

    sur_cpu=True (questions) : le modèle d'embeddings tourne sur le processeur pour laisser la carte graphique
    au modèle de réponse. sur_cpu=False (indexation) : carte graphique, beaucoup plus rapide.
    Ollama garde un modèle là où il l'a chargé, même si on change d'avis : on le décharge s'il est mal placé.
    """
    nom_complet = modele if ":" in modele else modele + ":latest"
    charge = next((m for m in appeler_get("/api/ps").get("models", []) if m["name"] == nom_complet), None)
    if charge and (charge["size_vram"] > 0) == sur_cpu:
        decharger_embedding(modele)
    # Pas de keep_alive ici : le délai de déchargement est celui d'Ollama (variable OLLAMA_KEEP_ALIVE, 5 min).
    corps = {"model": modele, "input": textes}
    if sur_cpu:
        corps["options"] = {"num_gpu": 0}
    vecteurs = np.array(appeler("/api/embed", corps)["embeddings"], dtype=np.float32)
    return vecteurs / np.linalg.norm(vecteurs, axis=1, keepdims=True)


_capacites = {}


def sait_reflechir(modele):
    if modele not in _capacites:
        _capacites[modele] = appeler("/api/show", {"model": modele}).get("capabilities", [])
    return "thinking" in _capacites[modele]


# --- Index SQLite -------------------------------------------------------------------------------

SCHEMA = """
CREATE TABLE IF NOT EXISTS meta (cle TEXT PRIMARY KEY, valeur TEXT);
CREATE TABLE IF NOT EXISTS fichiers (
    fichier TEXT PRIMARY KEY, empreinte TEXT, pages INTEGER, passages INTEGER, indexe_le TEXT);
CREATE TABLE IF NOT EXISTS passages (
    id INTEGER PRIMARY KEY, source TEXT, fichier TEXT, page INTEGER, rang INTEGER, rubrique TEXT, texte TEXT,
    vecteur BLOB);
CREATE INDEX IF NOT EXISTS passages_fichier ON passages(fichier);
CREATE VIRTUAL TABLE IF NOT EXISTS passages_mots USING fts5(texte, tokenize='unicode61 remove_diacritics 2');
"""


def nom_index(source, modele):
    return f"{source}__{re.sub(r'[^A-Za-z0-9.-]+', '-', modele)}.sqlite"


def ouvrir_base(source, modele):
    DOSSIER_INDEX.mkdir(exist_ok=True)
    base = sqlite3.connect(DOSSIER_INDEX / nom_index(source, modele))
    base.executescript(SCHEMA)
    return base


# Fichiers venus d'un Mac : un « / » du Finder (interdit sous Windows) est stocké comme caractère privé U+F022,
# invisible à l'écran (ex. « Bascule Data/JK »). On le remet pour l'affichage et les citations.
CARACTERES_MAC = str.maketrans({0xF020: '"', 0xF021: "*", 0xF022: "/", 0xF023: "<", 0xF024: ">",
                                0xF025: "?", 0xF026: "\\", 0xF027: "|"})


def nom_affiche(fichier):
    return Path(fichier).name.translate(CARACTERES_MAC)


def titre_du_cours(fichier):
    return Path(fichier).stem.translate(CARACTERES_MAC)


def texte_a_vectoriser(fichier, page, texte, rubrique=""):
    # Le titre du cours et la rubrique aident le modèle d'embeddings à situer un passage isolé.
    contexte = f"{titre_du_cours(fichier)} — {rubrique}" if rubrique else titre_du_cours(fichier)
    return f"{contexte} (page {page})\n{texte}"


# --- Recherche ----------------------------------------------------------------------------------

MOTS_VIDES = set("""
a à au aux avec ce ces cet cette comment d dans de des du elle en est et être il ils je l la le les leur
lors mais me même ne ni nous on ou où par pas peut pour pourquoi qu que quel quelle quelles quels qui quoi
sa se ses si son sont sur ta te tes ton tu un une vos votre vous y explique expliquer définir définition
donne donner décris décrire rôle principe fonctionnement quoi sert cours entre plus moins
""".split())


def requete_mots(question):
    """Transforme la question en requête mots-clés FTS5 (mots importants reliés par OR)."""
    mots = [m for m in re.findall(r"[\wÀ-ÿ]+", question.lower()) if m not in MOTS_VIDES and (len(m) > 2 or m.isdigit())]
    return " OR ".join(f'"{m}"' for m in dict.fromkeys(mots))


class Index:
    """Index d'une source (ex. « demo ») pour un modèle d'embeddings donné."""

    def __init__(self, source, modele=EMBEDDING_PAR_DEFAUT):
        chemin = DOSSIER_INDEX / nom_index(source, modele)
        if not chemin.exists():
            raise FileNotFoundError(f"Index absent : {chemin}. Lance d'abord : python scripts/indexer.py {source}")
        self.source, self.modele = source, modele
        # Lecture seule, partagée entre les requêtes du service (service_rag.py) : plusieurs threads.
        self.base = sqlite3.connect(chemin, check_same_thread=False)
        lignes = self.base.execute(
            "SELECT id, fichier, page, rubrique, texte, vecteur FROM passages ORDER BY id").fetchall()
        self.ids = [l[0] for l in lignes]
        self.infos = {l[0]: {"source": source, "fichier": l[1], "page": l[2], "rubrique": l[3], "texte": l[4]}
                      for l in lignes}
        self.vecteurs = np.vstack([np.frombuffer(l[5], dtype=np.float32) for l in lignes])
        self.par_page = {}
        for pid, info in self.infos.items():
            self.par_page.setdefault((info["fichier"], info["page"]), []).append(pid)

    def ajouter_pages_voisines(self, resultats, nb_premiers=VOISINS_PREMIERS, maximum=VOISINS_MAXIMUM):
        """Ajoute les pages juste avant et juste après les meilleurs extraits : une section de cours déborde
        souvent d'une page à l'autre (ex. « 1.2 La composition » p. 6, détail des éléments p. 7)."""
        deja = {r["id"] for r in resultats}
        ajouts = []
        for r in resultats[:nb_premiers]:
            for decalage in (-1, 1):
                for pid in self.par_page.get((r["fichier"], r["page"] + decalage), []):
                    if pid not in deja and len(resultats) + len(ajouts) < maximum:
                        deja.add(pid)
                        ajouts.append({**self.infos[pid], "id": pid, "score": 0.0, "similarite": None,
                                       "voisin": True})
        return resultats + ajouts

    def extraits(self, question, mode=MODE_RECHERCHE):
        """Extraits à donner au modèle : recherche + pages voisines, remis dans l'ordre du cours
        pour qu'il les lise comme un texte suivi."""
        resultats = self.ajouter_pages_voisines(self.rechercher(question, k=NB_EXTRAITS, mode=mode))
        return sorted(resultats, key=lambda r: (r["fichier"], r["page"], r["id"]))

    def rechercher(self, question, k=NB_EXTRAITS, mode=MODE_RECHERCHE, sur_cpu=True, profondeur=40):
        """Renvoie les k meilleurs passages.

        mode « sens »    : uniquement les embeddings (proximité de sens) ;
        mode « hybride » : embeddings + mots-clés, fusionnés par rang (Reciprocal Rank Fusion).
        """
        q = embeddings(self.modele, [MODELES_EMBEDDING[self.modele] + question], sur_cpu=sur_cpu)[0]
        similarites = self.vecteurs @ q
        ordre_sens = [self.ids[i] for i in np.argsort(-similarites)[:profondeur]]
        score = {pid: 1 / (60 + r) for r, pid in enumerate(ordre_sens)}
        if mode == "hybride" and (requete := requete_mots(question)):
            ordre_mots = [r[0] for r in self.base.execute(
                "SELECT rowid FROM passages_mots WHERE passages_mots MATCH ? ORDER BY bm25(passages_mots) LIMIT ?",
                (requete, profondeur))]
            for r, pid in enumerate(ordre_mots):
                score[pid] = score.get(pid, 0) + 1 / (60 + r)
        meilleurs = sorted(score, key=score.get, reverse=True)[:k]
        sim = dict(zip(self.ids, similarites))
        return [{**self.infos[pid], "id": pid, "score": round(score[pid], 4), "similarite": round(float(sim[pid]), 3)}
                for pid in meilleurs]


# --- Réponse ------------------------------------------------------------------------------------

def construire_message(question, passages, reponse_eleve=None):
    blocs = [f"SOURCE : [{nom_affiche(p['fichier'])}, p. {p['page']}]"
             + (f"\nRubrique : {p['rubrique']}" if p.get("rubrique") else "") + f"\n{p['texte']}"
             for p in passages]
    message = "EXTRAITS DU COURS :\n\n" + "\n\n".join(blocs) + f"\n\n---\nQUESTION : {question}"
    if reponse_eleve is not None:
        message += f"\n\n---\nRÉPONSE RÉDIGÉE PAR L'ÉLÈVE :\n{reponse_eleve}\n\n---\nCorrige cette réponse."
    return message


# --- Réparation des citations --------------------------------------------------------------------
# Gemma écrit parfois un octet brut (« <0xC2> ») ou abîme un nom de fichier dans une citation
# (« Servomécanisme2s.pdf » pour « Servomécanismes.pdf ») : 2 citations sur 68 au comparatif.
# Chaque citation est recalée sur l'étiquette SOURCE la plus proche parmi les extraits fournis, mais seulement
# si la ressemblance est très forte : « Filtrage » n'est pas changé en « Filtrage suite » (0,82).

OCTET_BRUT = re.compile(r"<0x[0-9A-Fa-f]{2}>")
CITATION_REPONSE = re.compile(r"\[([^\[\]]+?),(\s*p(?:age|\.)\s*(\d+)[^\[\]]*)\]")
SEUIL_RESSEMBLANCE = 0.9


def _nom_compare(nom):
    return re.sub(r"\s+", " ", nom.lower().removesuffix(".pdf").strip())


def reparer_citations(texte, passages):
    """Renvoie (texte réparé, liste des réparations faites, ex. « Servo2….pdf → Servo….pdf »)."""
    etiquettes = {}
    for p in passages:
        etiquettes.setdefault(nom_affiche(p["fichier"]), set()).add(p["page"])
    reparations = []

    def recaler(m):
        cite = m.group(1)
        propre = OCTET_BRUT.sub("", cite).strip()
        nouveau = propre
        if propre not in etiquettes and etiquettes:
            page = int(m.group(3))
            ressemblance, page_presente, candidat = max(
                (difflib.SequenceMatcher(None, _nom_compare(propre), _nom_compare(e)).ratio(), page in pages, e)
                for e, pages in etiquettes.items())
            if ressemblance >= SEUIL_RESSEMBLANCE:
                nouveau = candidat
        if nouveau != cite:
            reparations.append(f"{cite} → {nouveau}")
        return f"[{nouveau},{m.group(2)}]"

    texte = CITATION_REPONSE.sub(recaler, texte)
    restants = len(OCTET_BRUT.findall(texte))
    if restants:
        reparations.append(f"{restants} caractère(s) parasite(s) <0x..> retiré(s) hors citations")
        texte = OCTET_BRUT.sub("", texte)
    return texte, reparations


class AffichageRepare:
    """Pour l'affichage au fil de l'eau : retient le texte d'une citation tant que son « ] » n'est pas arrivé,
    puis l'affiche réparée. Le texte final complet est réparé à part par reparer_citations()."""

    def __init__(self, passages, afficher):
        self.passages, self.afficher, self.tampon = passages, afficher, ""

    def __call__(self, morceau):
        self.tampon += morceau
        coupe = len(self.tampon)
        ouvert = self.tampon.rfind("[")
        if ouvert > self.tampon.rfind("]") and coupe - ouvert < 300:
            coupe = ouvert  # citation en cours : on attend sa fin
        debut_octet = re.search(r"<(0(x[0-9A-Fa-f]?)?)?$", self.tampon[:coupe])
        if debut_octet:
            coupe = debut_octet.start()  # peut-être le début d'un « <0xC2> »
        pret, self.tampon = self.tampon[:coupe], self.tampon[coupe:]
        if pret:
            self.afficher(reparer_citations(pret, self.passages)[0])

    def terminer(self):
        if self.tampon:
            self.afficher(reparer_citations(self.tampon, self.passages)[0])
            self.tampon = ""


def repondre(modele, question, passages, afficher=None, reponse_eleve=None):
    """Pose la question au modèle avec les extraits ; mesure le temps avant le premier mot et la vitesse.

    reponse_eleve : si fournie, le modèle corrige cette réponse (mode correction) au lieu de répondre.
    afficher : fonction appelée avec chaque morceau de texte (pour l'afficher au fil de l'eau), ou None.
    La réponse renvoyée a ses citations réparées ; le texte brut du modèle reste dans « reponse_brute ».
    """
    systeme = PROMPT_CORRECTION if reponse_eleve is not None else PROMPT_SYSTEME
    corps = {
        "model": modele,
        "messages": [{"role": "system", "content": systeme},
                     {"role": "user", "content": construire_message(question, passages, reponse_eleve)}],
        "stream": True,
        "options": {"num_ctx": NUM_CTX, "temperature": TEMPERATURE, "seed": 42, "num_predict": 2000},
    }
    if sait_reflechir(modele):
        corps["think"] = False
    req = urllib.request.Request(
        OLLAMA + "/api/chat", data=json.dumps(corps).encode(), headers={"Content-Type": "application/json"},
    )
    debut = time.perf_counter()
    premier_mot = None
    morceaux = []
    affichage = AffichageRepare(passages, afficher) if afficher else None
    with urllib.request.urlopen(req, timeout=1800) as r:
        for ligne in r:
            m = json.loads(ligne)
            texte = m.get("message", {}).get("content", "")
            if texte:
                if premier_mot is None:
                    premier_mot = time.perf_counter() - debut
                morceaux.append(texte)
                if affichage:
                    affichage(texte)
            if m.get("done"):
                fin = m
    if affichage:
        affichage.terminer()
    brute = "".join(morceaux).strip()
    reponse, reparations = reparer_citations(brute, passages)
    return {
        "reponse": reponse,
        "reponse_brute": brute,
        "reparations": reparations,
        "premier_mot_s": round(premier_mot or 0, 2),
        "chargement_s": round(fin.get("load_duration", 0) / 1e9, 2),
        "tokens_question": fin.get("prompt_eval_count", 0),
        "lecture_tok_s": round(fin["prompt_eval_count"] / (fin["prompt_eval_duration"] / 1e9), 1)
        if fin.get("prompt_eval_duration") else None,
        "tokens_reponse": fin.get("eval_count", 0),
        "generation_tok_s": round(fin["eval_count"] / (fin["eval_duration"] / 1e9), 1)
        if fin.get("eval_duration") else None,
        "duree_totale_s": round(time.perf_counter() - debut, 2),
    }
