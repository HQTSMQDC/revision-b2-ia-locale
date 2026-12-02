"""Banque de questions de révision, créées à partir des pages d'un cours par l'IA locale (generer_questions.py).

Une banque par cours : banque_questions/<source>/<titre du cours>.json (+ une version lisible .md à côté).
La source (demo, part66…) sépare les banques comme les index : supprimer banque_questions/demo/
supprime toutes les questions des cours de démonstration.

Usage (depuis la racine du projet, avec $env:PYTHONIOENCODING='utf-8') :
  python scripts\\banque_questions.py pages "Cours de démonstration" 12-16 [--images auto|toutes|aucune]
      texte des pages (sans en-têtes ni pieds de page), images des pages à schémas, questions déjà créées
  python scripts\\banque_questions.py ajouter brouillon.json [--sans-rag]
      contrôle les questions du brouillon (structure, preuve présente dans la page, doublons), mélange les
      réponses des QCM, vérifie que la recherche de l'IA retrouve la page, puis enregistre
  python scripts\\banque_questions.py statut "Cours de démonstration" valider 1,3,5-8   (ou rejeter, a_valider ; ou « tout »)
  python scripts\\banque_questions.py verifier "Cours de démonstration"   (après une modification à la main du .json)
  python scripts\\banque_questions.py module "Cours de démonstration" M5   (classer ou reclasser un cours)
  python scripts\\banque_questions.py bilan [--source demo]

L'appli Android lit directement ce format : le service RAG lui envoie les questions validées (GET /banque,
fonction banque_pour_appli). Chaque cours a un module (M3…M14) et chaque question un chapitre : l'appli range
les QCM par module puis par chapitre. Questions rédigées : module 7 seulement (épreuve « QD » de l'appli).
"""

import argparse
import difflib
import hashlib
import json
import random
import re
import sys
import tempfile
import unicodedata
from datetime import date
from pathlib import Path

import fitz  # PyMuPDF

from indexer import decouper_document, est_fichier_mac, extraire_pages
from rag_commun import DOSSIER_COURS, RACINE, Index, nom_affiche, titre_du_cours

DOSSIER_BANQUE = RACINE / "banque_questions"
DOSSIER_IMAGES = Path(tempfile.gettempdir()) / "banque_questions_b2"
FORMAT = "banque-questions-b2/1"
TYPES = ("qcm", "redaction")
DIFFICULTES = ("facile", "moyen", "difficile")
STATUTS = {"a_valider": "⏳ à valider", "validee": "✅ validée", "rejetee": "❌ rejetée"}
MODULES = ("M3", "M4", "M5", "M6", "M7", "M8", "M9", "M10", "M13", "M14")  # modules de l'appli (licence B2)
MODULES_REDACTION = ("M7",)  # questions à développer : épreuve « QD » du module 7 seulement (choix utilisateur)
CHAMPS_INTERNES = ("rag", "remarques")  # utiles au portable seulement : pas envoyés à l'appli
SEUIL_DOUBLON = 0.85     # ressemblance entre deux énoncés au-dessus de laquelle c'est la même question
SEUIL_PREUVE = 0.9       # part de la preuve retrouvée mot pour mot dans la page (si pas trouvée telle quelle)
NB_EXTRAITS_RAG = 8      # comme le service : la page doit être dans les 8 extraits trouvés
IMAGE_MIN = 0.1          # part de la page couverte par des images au-delà de laquelle on la montre
DESSINS_MIN = 40         # nombre de tracés vectoriels (schéma dessiné, tableau) au-delà duquel on la montre
TEXTE_MIN = 300          # page presque sans texte : on la montre (schéma seul)
DPI_IMAGE = 130


def erreur(message):
    sys.exit(f"ERREUR : {message}")


# --- Retrouver un cours ---------------------------------------------------------------------------

def tous_les_pdf(source=None):
    dossiers = [DOSSIER_COURS / source] if source else [d for d in DOSSIER_COURS.iterdir() if d.is_dir()]
    return sorted(p for d in dossiers for p in d.rglob("*")
                  if p.suffix.lower() == ".pdf" and not est_fichier_mac(p))


def decrire(chemin):
    """(source, fichier) d'un PDF : fichier = chemin relatif à cours/<source>/, comme dans l'index."""
    relatif = chemin.resolve().relative_to(DOSSIER_COURS.resolve())
    return relatif.parts[0], "/".join(relatif.parts[1:])


def simplifier(texte):
    texte = unicodedata.normalize("NFKD", texte.translate({0xF022: "/"}))
    return "".join(c for c in texte if not unicodedata.combining(c)).casefold()


def trouver_pdf(nom, source=None):
    for chemin in (Path(nom), DOSSIER_COURS / (source or "") / nom):
        if chemin.suffix.lower() == ".pdf" and chemin.is_file():
            return chemin
    cherche = simplifier(nom.replace("\\", "/").removesuffix(".pdf"))
    pdfs = tous_les_pdf(source)
    exacts = [p for p in pdfs if simplifier(titre_du_cours(p.name)) == cherche]
    proches = exacts or [p for p in pdfs if cherche in simplifier(p.relative_to(DOSSIER_COURS).as_posix())]
    if len(proches) == 1:
        return proches[0]
    if not proches:
        idees = difflib.get_close_matches(cherche, [simplifier(titre_du_cours(p.name)) for p in pdfs], n=5)
        erreur(f"aucun PDF ne correspond à « {nom} »." + (f" Noms proches : {', '.join(idees)}" if idees else ""))
    liste = "\n".join(f"  - {p.relative_to(DOSSIER_COURS)}" for p in proches[:20])
    erreur(f"plusieurs PDF correspondent à « {nom} », précise :\n{liste}")


def lire_plage(plage, nb_pages):
    pages = set()
    for morceau in plage.replace(" ", "").split(","):
        debut, _, fin = morceau.partition("-")
        try:
            pages.update(range(int(debut), int(fin or debut) + 1))
        except ValueError:
            erreur(f"plage de pages illisible : « {plage} » (exemple : 12-16 ou 3,5,8-10)")
    hors = [p for p in pages if not 1 <= p <= nb_pages]
    if hors:
        erreur(f"pages hors du PDF ({nb_pages} pages) : {sorted(hors)}")
    return sorted(pages)


def lire_module(texte):
    """« 5 », « M5 », « m05 », « Module 5 » -> « M5 » ; None si vide ; arrêt si le module n'existe pas dans l'appli."""
    if texte in (None, ""):
        return None
    m = re.fullmatch(r"\s*(?:module|mod|m)?\s*0*(\d{1,2})\s*", str(texte), re.IGNORECASE)
    module = f"M{m.group(1)}" if m else None
    if module not in MODULES:
        erreur(f"module « {texte} » inconnu (modules de l'appli : {', '.join(MODULES)})")
    return module


def deviner_module(fichier):
    """Module lisible dans le chemin du PDF (« Module 5/… », « M5 Digital… »), sinon None."""
    for m in re.finditer(r"(?:\bmodule\s*|\bmod\s*|\bM)0*(\d{1,2})\b", fichier, re.IGNORECASE):
        if f"M{m.group(1)}" in MODULES:
            return f"M{m.group(1)}"
    return None


def plage_lisible(pages):
    pages, morceaux = sorted(set(pages)), []
    for p in pages:
        if morceaux and p == morceaux[-1][1] + 1:
            morceaux[-1][1] = p
        else:
            morceaux.append([p, p])
    return ", ".join(f"{a}" if a == b else f"{a}-{b}" for a, b in morceaux) or "aucune"


# --- La banque d'un cours -------------------------------------------------------------------------

def empreinte_courte(texte):
    return hashlib.sha1(texte.encode("utf-8")).hexdigest()[:6]


def chemin_banque(source, fichier):
    """banque_questions/<source>/<titre>.json ; si deux cours ont le même titre, on ajoute une empreinte."""
    titre = re.sub(r'[<>:"/\\|?*]', "-", titre_du_cours(fichier))
    chemin = DOSSIER_BANQUE / source / f"{titre}.json"
    if chemin.exists() and json.loads(chemin.read_text(encoding="utf-8"))["fichier"] != fichier:
        chemin = DOSSIER_BANQUE / source / f"{titre} ({empreinte_courte(fichier)}).json"
    return chemin


def charger_banque(source, fichier):
    chemin = chemin_banque(source, fichier)
    if chemin.exists():
        return chemin, json.loads(chemin.read_text(encoding="utf-8"))
    return chemin, {"format": FORMAT, "source": source, "fichier": fichier, "cours": titre_du_cours(fichier),
                    "module": None, "nb_pages": None, "pages_traitees": [], "questions": []}


def trouver_banque(nom):
    cherche = simplifier(nom.removesuffix(".json").removesuffix(".pdf"))
    banques = sorted(DOSSIER_BANQUE.glob("*/*.json"))
    exacts = [b for b in banques if simplifier(b.stem) == cherche]
    proches = exacts or [b for b in banques if cherche in simplifier(str(b.relative_to(DOSSIER_BANQUE)))]
    if len(proches) != 1:
        liste = "\n".join(f"  - {b.relative_to(DOSSIER_BANQUE)}" for b in proches) or "  (aucune)"
        erreur(f"{'aucune' if not proches else 'plusieurs'} banque(s) pour « {nom} » :\n{liste}")
    return proches[0], json.loads(proches[0].read_text(encoding="utf-8"))


ORDRE_BANQUE = ("format", "source", "fichier", "cours", "module", "nb_pages", "pages_traitees", "questions")


def enregistrer(chemin, banque):
    banque["questions"].sort(key=lambda q: q["numero"])
    banque = {k: banque.get(k) for k in ORDRE_BANQUE} | {k: v for k, v in banque.items() if k not in ORDRE_BANQUE}
    banque["questions"] = [{k: q[k] for k in ORDRE_CHAMPS if k in q} | {k: v for k, v in q.items() if k not in ORDRE_CHAMPS}
                           for q in banque["questions"]]
    chemin.parent.mkdir(parents=True, exist_ok=True)
    chemin.write_text(json.dumps(banque, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    chemin.with_suffix(".md").write_text(en_markdown(banque), encoding="utf-8")


def en_markdown(banque):
    qs = banque["questions"]
    compte = {s: sum(q["statut"] == s for q in qs) for s in STATUTS}
    lignes = [f"# {banque['cours']} : banque de questions", "",
              f"Module : {banque.get('module') or 'à définir'} · Source : {banque['source']} · "
              f"Fichier : `{banque['fichier']}`  ",
              f"{len(qs)} questions : {compte['validee']} validées, {compte['a_valider']} à valider, "
              f"{compte['rejetee']} rejetées · Pages traitées : {plage_lisible(banque['pages_traitees'])}"
              f"{' sur ' + str(banque['nb_pages']) if banque['nb_pages'] else ''}", ""]
    for q in qs:
        pages = ", ".join(str(p) for p in q["pages"])
        type_ = "QCM" if q["type"] == "qcm" else "Rédaction"
        lignes += [f"## n° {q['numero']} · {type_} · {q.get('chapitre') or 'chapitre ?'} · p. {pages} · "
                   f"{q['difficulte']} · {STATUTS[q['statut']]}", "",
                   f"**{q['question']}**", ""]
        if q["type"] == "qcm":
            for i, choix in enumerate(q["choix"]):
                lettre = "ABC"[i]
                lignes.append(f"- **{lettre}. {choix}** ✔" if i == q["bonne_reponse"] else f"- {lettre}. {choix}")
            lignes += ["", f"*Explication :* {q['explication']}"]
        else:
            lignes += [f"*Réponse attendue :* {q['reponse_attendue']}", "", "*Points clés :*"]
            lignes += [f"- {p}" for p in q["points_cles"]]
        lignes.append("")
        for preuve in q["preuves"]:  # preuve tirée d'un schéma = description, pas une citation
            lignes.append(f"> {preuve}" if q.get("preuve_visuelle") else f"> « {preuve} »")
        rag = q.get("rag") or {}
        if "rang" in rag:
            lignes += ["", f"Recherche de l'IA : {'page trouvée, extrait n° ' + str(rag['rang']) if rag['rang'] else '⚠ page NON trouvée dans les ' + str(NB_EXTRAITS_RAG) + ' extraits'}"]
        if q.get("remarques"):
            lignes += ["", f"Remarques : {' ; '.join(q['remarques'])}"]
        lignes.append("")
    return "\n".join(lignes)


# --- Contrôles ------------------------------------------------------------------------------------

def normaliser(texte):
    texte = unicodedata.normalize("NFKC", texte).casefold()
    texte = texte.translate(str.maketrans({"’": "'", "‘": "'", "«": '"', "»": '"', "“": '"', "”": '"',
                                           "–": "-", "—": "-", " ": " ", " ": " "}))
    texte = re.sub(r"(\w)-\s*\n\s*(\w)", r"\1\2", texte)       # mot coupé en fin de ligne
    texte = re.sub(r"\s+", " ", texte)
    return re.sub(r" ?([:;!?,.()\"'/=]) ?", r"\1", texte).strip()


def preuve_trouvee(preuve, texte_pages):
    """La preuve est-elle dans le texte des pages ? Mot pour mot (à la mise en forme près), ou presque."""
    p, t = normaliser(preuve), normaliser(texte_pages)
    if len(p) < 15:
        return False, "trop courte pour prouver quelque chose"
    if p in t:
        return True, ""
    blocs = difflib.SequenceMatcher(None, p, t, autojunk=False).get_matching_blocks()
    part = sum(b.size for b in blocs if b.size >= 4) / len(p)
    if part >= SEUIL_PREUVE:
        return True, f"retrouvée à {part:.0%} (légères différences)"
    return False, f"introuvable dans la page (seulement {part:.0%} retrouvé)"


def ressemblance(a, b):
    return difflib.SequenceMatcher(None, normaliser(a), normaliser(b)).ratio()


def part_commune(a, b):
    """Part du plus court des deux textes qu'on retrouve dans l'autre (« champ SSM ? » dans « champ SSM (Sign…) ? »)."""
    court, long_ = sorted((normaliser(a), normaliser(b)), key=len)
    blocs = difflib.SequenceMatcher(None, court, long_, autojunk=False).get_matching_blocks()
    return sum(b.size for b in blocs if b.size >= 4) / max(1, len(court))


def reponse_juste(q):
    if q["type"] == "qcm":
        return q["choix"][q["bonne_reponse"]] if q.get("bonne_reponse") in (0, 1, 2) and len(q.get("choix", [])) == 3 else ""
    return q.get("reponse_attendue", "")


def comparer_doublon(q, autre):
    """« doublon » (refusé), « probable » (signalé, à trancher) ou None.
    L'énoncé seul ne suffit pas : « quels bits occupe le label ? » et « quels bits occupe le SDI ? » ne diffèrent
    que d'un mot mais sont deux questions. On regarde donc aussi si la bonne réponse est la même."""
    enonce, enonce_autre = q.get("question", ""), autre["question"]
    if q["type"] == autre["type"] == "redaction":
        meme_reponse = True  # peu nombreuses, longues réponses : on juge sur l'énoncé
    else:
        a, b = reponse_juste(q), reponse_juste(autre)
        meme_reponse = max(ressemblance(a, b), part_commune(a, b)) >= 0.8
    proche = ressemblance(enonce, enonce_autre)
    if proche >= 0.97 or (proche >= SEUIL_DOUBLON and meme_reponse):
        return "doublon"
    if meme_reponse and part_commune(enonce, enonce_autre) >= SEUIL_DOUBLON:
        return "probable"
    return None


def controler(q, nb_pages, textes, module):
    """Renvoie (erreurs, remarques) pour une question au format de la banque."""
    erreurs, remarques = [], []
    if q.get("type") not in TYPES:
        erreurs.append(f"type « {q.get('type')} » inconnu (qcm ou redaction)")
        return erreurs, remarques
    if q["type"] == "redaction" and module not in MODULES_REDACTION:
        erreurs.append(f"question rédigée refusée : seulement en {', '.join(MODULES_REDACTION)} (épreuve QD), "
                       f"ce cours est en {module or 'module inconnu'}")
    if not str(q.get("question", "")).strip():
        erreurs.append("énoncé vide")
    if not str(q.get("chapitre", "")).strip():
        erreurs.append("chapitre manquant (titre du chapitre du cours)")
    pages = q.get("pages")
    if not isinstance(pages, list) or not pages or not all(isinstance(p, int) and 1 <= p <= nb_pages for p in pages):
        erreurs.append(f"« pages » doit être une liste de numéros entre 1 et {nb_pages}")
        return erreurs, remarques
    if q.get("difficulte") not in DIFFICULTES:
        erreurs.append(f"difficulté « {q.get('difficulte')} » inconnue ({', '.join(DIFFICULTES)})")
    if q["type"] == "qcm":
        choix = q.get("choix", [])
        if len(choix) != 3 or not all(str(c).strip() for c in choix):
            erreurs.append("un QCM a exactement 3 réponses non vides")
        elif len({normaliser(c) for c in choix}) < 3:
            erreurs.append("deux réponses du QCM sont identiques")
        elif q.get("bonne_reponse") not in (0, 1, 2):
            erreurs.append("« bonne_reponse » doit valoir 0, 1 ou 2")
        else:
            bonne = len(choix[q["bonne_reponse"]])
            autres = max(len(c) for i, c in enumerate(choix) if i != q["bonne_reponse"])
            if bonne > 40 and bonne > 1.6 * autres:
                remarques.append("la bonne réponse est nettement plus longue que les autres (indice involontaire)")
        if not str(q.get("explication", "")).strip():
            erreurs.append("explication manquante")
    else:
        if not str(q.get("reponse_attendue", "")).strip():
            erreurs.append("réponse attendue manquante")
        if not isinstance(q.get("points_cles"), list) or len(q["points_cles"]) < 2:
            erreurs.append("au moins 2 points clés pour une question rédigée")
    preuves = q.get("preuves")
    if not isinstance(preuves, list) or not preuves or not all(str(p).strip() for p in preuves):
        erreurs.append("au moins une preuve (phrase recopiée du cours)")
    elif not q.get("preuve_visuelle"):
        texte = "\n".join(textes.get(p, "") for p in pages)
        for preuve in preuves:
            ok, detail = preuve_trouvee(preuve, texte)
            if not ok:
                erreurs.append(f"preuve {detail} : « {preuve[:80]} »")
            elif detail:
                remarques.append(f"preuve {detail}")
    else:
        remarques.append("preuve tirée d'un schéma : non vérifiable automatiquement")
    return erreurs, remarques


def textes_bruts(chemin):
    with fitz.open(chemin) as doc:
        return {i: p.get_text() for i, p in enumerate(doc, 1)}, len(doc)


def verifier_rag(source, fichier, questions):
    """Rang de la page de chaque question dans les extraits que l'IA trouverait (None = absente)."""
    try:
        index = Index(source)
    except FileNotFoundError:
        print(f"(Recherche de l'IA non vérifiée : la source « {source} » n'est pas indexée.)")
        return
    try:
        for q in questions:
            trouves = index.rechercher(q["question"], k=NB_EXTRAITS_RAG)
            rang = next((r for r, p in enumerate(trouves, 1)
                         if p["fichier"] == fichier and p["page"] in q["pages"]), None)
            q["rag"] = {"rang": rang, "date": date.today().isoformat()}
    except Exception as e:  # Ollama arrêté…
        print(f"(Recherche de l'IA non vérifiée : {type(e).__name__} : {e})")


# --- Commandes ------------------------------------------------------------------------------------

def pages_a_montrer(doc, pages, mode):
    if mode == "aucune":
        return []
    if mode == "toutes":
        return pages
    montrer = []
    for n in pages:
        page = doc[n - 1]
        surface = abs(page.rect)
        images = sum(abs(fitz.Rect(i["bbox"]) & page.rect) for i in page.get_image_info()) / surface
        if images >= IMAGE_MIN or len(page.get_drawings()) >= DESSINS_MIN or len(page.get_text().strip()) < TEXTE_MIN:
            montrer.append(n)
    return montrer


def commande_pages(args):
    chemin = trouver_pdf(args.cours, args.source)
    source, fichier = decrire(chemin)
    with fitz.open(chemin) as doc:
        nb_pages = len(doc)
        pages = lire_plage(args.pages, nb_pages)
        images = pages_a_montrer(doc, pages, args.images)
        DOSSIER_IMAGES.mkdir(parents=True, exist_ok=True)
        fichiers_images = {}
        for n in images:
            sortie = DOSSIER_IMAGES / f"{empreinte_courte(fichier)}_p{n:03d}.png"
            doc[n - 1].get_pixmap(dpi=DPI_IMAGE).save(sortie)
            fichiers_images[n] = sortie
    propres = dict(extraire_pages(chemin))
    rubriques = {}
    for page, _, _, rubrique in decouper_document(sorted(propres.items())):
        rubriques.setdefault(page, rubrique)
    banque_chemin, banque = charger_banque(source, fichier)
    deja = [q for q in banque["questions"] if set(q["pages"]) & set(pages)]

    print(f"COURS   : {titre_du_cours(fichier)}")
    print(f"SOURCE  : {source}")
    print(f"FICHIER : {fichier}")
    print(f"PAGES   : {plage_lisible(pages)} (le PDF en a {nb_pages})")
    print(f"BANQUE  : {banque_chemin.relative_to(RACINE)} ({len(banque['questions'])} questions, "
          f"pages déjà traitées : {plage_lisible(banque['pages_traitees'])})")
    if banque.get("module"):
        print(f"MODULE  : {banque['module']} (déjà enregistré pour ce cours)")
    else:
        idee = deviner_module(fichier)
        print(f"MODULE  : à définir" + (f" — {idee} d'après le nom du fichier, à confirmer" if idee
                                         else " — demande-le à l'utilisateur"))
    print(f"RÉDACTION : {'possible (module de l’épreuve QD)' if banque.get('module') in MODULES_REDACTION else 'QCM seulement (questions rédigées : ' + ', '.join(MODULES_REDACTION) + ' uniquement)'}")
    chapitres = sorted({q["chapitre"] for q in banque["questions"] if q.get("chapitre")})
    print(f"CHAPITRES DÉJÀ UTILISÉS : {' | '.join(chapitres) if chapitres else '(aucun)'}")
    for n in pages:
        print(f"\n===== PAGE {n} =====")
        if rubriques.get(n):
            print(f"Rubrique : {rubriques[n]}")
        print(propres.get(n, "(pas de texte exploitable : schéma seul, sommaire ou page presque vide)"))
        if n in fichiers_images:
            print(f"[Image de la page à regarder : {fichiers_images[n]}]")
    print("\n===== QUESTIONS DÉJÀ DANS LA BANQUE SUR CES PAGES =====")
    for q in deja:
        print(f"- n° {q['numero']} (p. {', '.join(map(str, q['pages']))}, {STATUTS[q['statut']]}) : {q['question']}")
    if not deja:
        print("(aucune)")


def depuis_brouillon(q):
    """Brouillon -> format de la banque. Pour un QCM, le brouillon donne « bonne » et « fausses » : les 3 réponses
    sont mélangées ici (au hasard mais toujours pareil pour une même question), pour que la bonne ne soit pas
    toujours à la même place."""
    q = dict(q)
    if "page" in q and "pages" not in q:
        q["pages"] = [q.pop("page")]
    if isinstance(q.get("preuves"), str):
        q["preuves"] = [q["preuves"]]
    if "preuve" in q and "preuves" not in q:
        q["preuves"] = [q.pop("preuve")]
    q.setdefault("difficulte", "moyen")
    if q.get("type") == "qcm" and "bonne" in q:
        bonne, fausses = q.pop("bonne"), list(q.pop("fausses", []))
        choix = [bonne] + fausses
        random.Random(normaliser(str(q.get("question", "")))).shuffle(choix)
        q["choix"], q["bonne_reponse"] = choix, choix.index(bonne)
    return q


ORDRE_CHAMPS = ("numero", "id", "type", "statut", "difficulte", "chapitre", "pages", "question", "choix", "bonne_reponse",
                "explication", "reponse_attendue", "points_cles", "preuves", "preuve_visuelle", "langue", "rag",
                "remarques", "cree_le")


def commande_ajouter(args):
    brouillon = json.loads(Path(args.brouillon).read_text(encoding="utf-8-sig"))
    chemin = trouver_pdf(brouillon["fichier"], brouillon.get("source"))
    source, fichier = decrire(chemin)
    textes, nb_pages = textes_bruts(chemin)
    banque_chemin, banque = charger_banque(source, fichier)
    banque["nb_pages"] = nb_pages
    module = lire_module(brouillon.get("module"))
    if banque.get("module") and module and module != banque["module"]:
        erreur(f"ce cours est déjà classé en {banque['module']} (le brouillon dit {module}). Pour le reclasser : "
               f"python scripts\\banque_questions.py module \"{banque['cours']}\" {module}")
    banque["module"] = banque.get("module") or module
    if not banque["module"]:
        erreur("module manquant : ajoute par exemple \"module\": \"M5\" au brouillon")
    existantes = list(banque["questions"])
    numero = max((q["numero"] for q in existantes), default=0)
    langue = brouillon.get("langue", "fr")

    acceptees, refusees = [], []
    for rang, brute in enumerate(brouillon["questions"], 1):
        q = depuis_brouillon(brute)
        q["chapitre"] = str(q.get("chapitre") or brouillon.get("chapitre") or "").strip()
        erreurs, remarques = controler(q, nb_pages, textes, banque["module"])
        probable = None
        for autre in [] if erreurs else existantes + acceptees:
            verdict = comparer_doublon(q, autre)
            if verdict == "doublon":
                erreurs.append(f"doublon de la n° {autre['numero']} : « {autre['question'][:70]} »")
                break
            if verdict == "probable" and probable is None:
                probable = autre["numero"]
        if probable is not None and not erreurs:
            remarques.append(f"doublon probable de la n° {probable} (même réponse) : à vérifier")
        if erreurs:
            refusees.append((rang, q.get("question", ""), erreurs))
            continue
        numero += 1
        q.update(numero=numero, id=f"{source}-{empreinte_courte(fichier)}-{numero:03d}", statut="a_valider",
                 langue=q.get("langue", langue), remarques=remarques, cree_le=date.today().isoformat())
        acceptees.append({k: q[k] for k in ORDRE_CHAMPS if k in q})

    if acceptees and not args.sans_rag:
        verifier_rag(source, fichier, acceptees)
    banque["questions"] = existantes + acceptees
    traitees = brouillon.get("pages_traitees") or [p for q in acceptees for p in q["pages"]]
    banque["pages_traitees"] = sorted(set(banque["pages_traitees"]) | set(traitees))
    enregistrer(banque_chemin, banque)

    print(f"{len(acceptees)} question(s) ajoutée(s), {len(refusees)} refusée(s) -> {banque_chemin.relative_to(RACINE)}")
    for q in acceptees:
        rag = (q.get("rag") or {}).get("rang", "?")
        rag = "non vérifiée" if rag == "?" else (f"page trouvée (extrait {rag})" if rag else "PAGE NON TROUVÉE")
        print(f"  + n° {q['numero']} ({q['type']}, p. {', '.join(map(str, q['pages']))}) recherche IA : {rag}"
              + (f" | {' ; '.join(q['remarques'])}" if q["remarques"] else ""))
    for rang, enonce, erreurs in refusees:
        print(f"  - question {rang} du brouillon REFUSÉE : « {enonce[:70]} »")
        for e in erreurs:
            print(f"      {e}")
    print(f"Version lisible : {banque_chemin.with_suffix('.md').relative_to(RACINE)}")


def lire_numeros(texte, questions):
    if texte == "tout":
        return {q["numero"] for q in questions}
    numeros = set()
    for morceau in texte.replace(" ", "").split(","):
        debut, _, fin = morceau.partition("-")
        try:
            numeros.update(range(int(debut), int(fin or debut) + 1))
        except ValueError:
            erreur(f"numéros illisibles : « {texte} » (exemple : 1,3,5-8 ou tout)")
    return numeros


def commande_statut(args):
    chemin, banque = trouver_banque(args.cours)
    numeros = lire_numeros(args.numeros, banque["questions"])
    inconnus = numeros - {q["numero"] for q in banque["questions"]}
    if inconnus:
        erreur(f"numéros absents de la banque : {sorted(inconnus)}")
    statut = {"valider": "validee", "rejeter": "rejetee", "a_valider": "a_valider"}[args.action]
    if statut == "validee":  # l'appli range par module et chapitre : pas de question validée sans eux
        incompletes = [q["numero"] for q in banque["questions"] if q["numero"] in numeros and not q.get("chapitre")]
        manques = (["module du cours manquant (commande module)"] if not banque.get("module") else []) + (
            [f"chapitre manquant pour les n° {incompletes}"] if incompletes else [])
        if manques:
            erreur("impossible de valider : " + " ; ".join(manques))
    for q in banque["questions"]:
        if q["numero"] in numeros:
            q["statut"] = statut
    enregistrer(chemin, banque)
    print(f"{len(numeros)} question(s) -> {STATUTS[statut]} ({chemin.relative_to(RACINE)})")


def commande_verifier(args):
    """Recontrôle toute une banque (après une correction à la main) et régénère la version lisible."""
    chemin, banque = trouver_banque(args.cours)
    pdf = DOSSIER_COURS / banque["source"] / banque["fichier"]
    if not pdf.exists():
        erreur(f"PDF introuvable : {pdf}")
    textes, nb_pages = textes_bruts(pdf)
    problemes = 0
    for q in banque["questions"]:
        erreurs, remarques = controler(q, nb_pages, textes, banque.get("module"))
        q["remarques"] = remarques
        verdicts = {} if erreurs or q["statut"] == "rejetee" else {
            autre["numero"]: comparer_doublon(q, autre) for autre in banque["questions"]
            if autre["numero"] < q["numero"] and autre["statut"] != "rejetee"}
        doublons = [n for n, v in verdicts.items() if v == "doublon"]
        probables = [n for n, v in verdicts.items() if v == "probable"]
        if doublons:
            erreurs.append(f"doublon de la n° {doublons[0]}")
        elif probables:
            remarques.append(f"doublon probable de la n° {probables[0]} (même réponse) : à vérifier")
        if erreurs:
            problemes += 1
            print(f"n° {q['numero']} : {' ; '.join(erreurs)}")
    if not args.sans_rag:
        verifier_rag(banque["source"], banque["fichier"], [q for q in banque["questions"] if q["statut"] != "rejetee"])
    enregistrer(chemin, banque)
    print(f"{len(banque['questions'])} questions contrôlées, {problemes} avec un problème. "
          f"Version lisible régénérée : {chemin.with_suffix('.md').relative_to(RACINE)}")


def commande_module(args):
    chemin, banque = trouver_banque(args.cours)
    ancien, banque["module"] = banque.get("module"), lire_module(args.module)
    enregistrer(chemin, banque)
    print(f"{banque['cours']} : module {ancien or 'non défini'} -> {banque['module']} ({chemin.relative_to(RACINE)})")
    if banque["module"] not in MODULES_REDACTION and any(q["type"] == "redaction" for q in banque["questions"]):
        print(f"ATTENTION : ce cours contient des questions rédigées, refusées hors {', '.join(MODULES_REDACTION)}. "
              f"Lance « verifier » pour les voir.")


def banque_pour_appli(sources):
    """Questions validées des sources demandées, cours par cours, au format de la banque sans les champs internes.
    C'est ce que le service RAG renvoie à l'appli (GET /banque)."""
    cours = []
    for source in sources:
        for chemin in sorted((DOSSIER_BANQUE / source).glob("*.json")):
            banque = json.loads(chemin.read_text(encoding="utf-8"))
            questions = [{k: v for k, v in q.items() if k not in CHAMPS_INTERNES}
                         for q in banque["questions"] if q["statut"] == "validee"]
            if questions:  # nom_fichier : nom à afficher (sans dossier, « / » des noms venus du Mac remis)
                cours.append({**{k: v for k, v in banque.items() if k != "questions"},
                              "nom_fichier": nom_affiche(banque["fichier"]), "questions": questions})
    return cours


def commande_bilan(args):
    sources = [args.source] if args.source else sorted(d.name for d in DOSSIER_BANQUE.glob("*") if d.is_dir())
    for source in sources:
        banques = sorted((DOSSIER_BANQUE / source).glob("*.json"))
        print(f"\n=== {source} : {len(banques)} cours avec des questions ===")
        total = {s: 0 for s in STATUTS}
        rag_ok = rag_total = 0
        for chemin in banques:
            b = json.loads(chemin.read_text(encoding="utf-8"))
            qs = b["questions"]
            compte = {s: sum(q["statut"] == s for q in qs) for s in STATUTS}
            for s in STATUTS:
                total[s] += compte[s]
            rangs = [q["rag"]["rang"] for q in qs if q["statut"] != "rejetee" and "rang" in (q.get("rag") or {})]
            rag_ok += sum(r is not None for r in rangs)
            rag_total += len(rangs)
            couvert = f"{len(b['pages_traitees'])}/{b['nb_pages']} p." if b.get("nb_pages") else "?"
            print(f"  {b.get('module') or '?':<4} {b['cours'][:55]:<55} {couvert:>9} | {len(qs):>3} q. ({compte['validee']} ✅ "
                  f"{compte['a_valider']} ⏳ {compte['rejetee']} ❌) | pages traitées : {plage_lisible(b['pages_traitees'])}")
        if (DOSSIER_COURS / source).is_dir():
            sans = len(tous_les_pdf(source)) - len(banques)
            print(f"  … et {sans} cours sans aucune question.")
        print(f"  Total : {sum(total.values())} questions ({total['validee']} validées, {total['a_valider']} à valider, "
              f"{total['rejetee']} rejetées). Recherche de l'IA : bonne page trouvée pour {rag_ok}/{rag_total}.")


def main():
    parser = argparse.ArgumentParser(description="Banque de questions de révision (skill questions-cours)")
    sous = parser.add_subparsers(dest="commande", required=True)
    p = sous.add_parser("pages", help="texte et images de pages d'un cours, questions déjà créées")
    p.add_argument("cours", help="nom (ou morceau du nom) du PDF, ou son chemin")
    p.add_argument("pages", help="ex. 12-16 ou 3,5,8-10")
    p.add_argument("--source", help="demo, part66… (par défaut : tous les dossiers de cours/)")
    p.add_argument("--images", choices=("auto", "toutes", "aucune"), default="auto",
                   help="pages à rendre en image (auto : celles qui ont des schémas ou peu de texte)")
    p = sous.add_parser("ajouter", help="contrôler et enregistrer les questions d'un brouillon JSON")
    p.add_argument("brouillon")
    p.add_argument("--sans-rag", action="store_true", help="ne pas vérifier la recherche de l'IA (Ollama arrêté…)")
    p = sous.add_parser("statut", help="valider / rejeter des questions")
    p.add_argument("cours", help="nom (ou morceau du nom) de la banque")
    p.add_argument("action", choices=("valider", "rejeter", "a_valider"))
    p.add_argument("numeros", help="ex. 1,3,5-8 ou tout")
    p = sous.add_parser("verifier", help="recontrôler une banque modifiée à la main")
    p.add_argument("cours")
    p.add_argument("--sans-rag", action="store_true")
    p = sous.add_parser("module", help="classer (ou reclasser) un cours dans un module de l'appli")
    p.add_argument("cours", help="nom (ou morceau du nom) de la banque")
    p.add_argument("module", help=f"un de : {', '.join(MODULES)}")
    p = sous.add_parser("bilan", help="avancement par cours")
    p.add_argument("--source")
    args = parser.parse_args()
    {"pages": commande_pages, "ajouter": commande_ajouter, "statut": commande_statut, "verifier": commande_verifier,
     "module": commande_module, "bilan": commande_bilan}[args.commande](args)


if __name__ == "__main__":
    main()
