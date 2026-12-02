"""Indexation des cours d'une source : PDF -> texte par page -> passages -> embeddings -> index SQLite.

Relançable à volonté : seuls les PDF nouveaux ou modifiés sont traités, et les PDF retirés du dossier
sont retirés de l'index. --tout reconstruit l'index de zéro.

Usage :
  python scripts/indexer.py demo                         (modèle d'embeddings par défaut)
  python scripts/indexer.py demo --modele qwen3-embedding:0.6b
  python scripts/indexer.py demo --tout
"""

import argparse
import hashlib
import re
import sys
import time
from collections import Counter
from datetime import datetime

import fitz  # PyMuPDF

from rag_commun import (DOSSIER_COURS, DOSSIER_INDEX, EMBEDDING_PAR_DEFAUT, MODELES_EMBEDDING, decharger_embedding,
                        embeddings, nom_index, ouvrir_base, texte_a_vectoriser, titre_du_cours)

TAILLE_PASSAGE = 1000   # caractères visés par passage (~250 tokens)
CHEVAUCHEMENT = 200     # caractères repris du passage précédent, pour ne pas couper une idée en deux
MIN_CARACTERES = 60     # en dessous, la page n'a pas assez de texte pour être utile (schéma seul…)
LOT_EMBEDDINGS = 16
REGLAGES = f"passage={TAILLE_PASSAGE};chevauchement={CHEVAUCHEMENT};min={MIN_CARACTERES};sans-sommaire;rubriques;v4"


def est_fichier_mac(chemin):
    return chemin.name.startswith("._") or chemin.name == ".DS_Store" or "__MACOSX" in chemin.parts


def lister_pdf(dossier):
    return sorted(p for p in dossier.rglob("*") if p.suffix.lower() == ".pdf" and not est_fichier_mac(p))


def empreinte(chemin):
    return hashlib.sha1(chemin.read_bytes()).hexdigest()


# --- Extraction et nettoyage --------------------------------------------------------------------

def forme(ligne):
    """Forme générique d'une ligne (chiffres remplacés) pour repérer en-têtes et pieds de page."""
    return re.sub(r"\d+", "#", ligne.strip().lower())


def est_sommaire(texte):
    """Page de sommaire : elle reprend tous les mots-clés du cours mais ne contient pas les réponses."""
    lignes = [l for l in texte.split("\n") if l.strip()]
    if not lignes:
        return False
    if re.match(r"\s*sommaire", lignes[0], re.IGNORECASE):
        return True
    # « Le théorème de Shannon-Nyquist 11 » : du texte suivi d'un n° de page (pas une table de vérité « 0 1 1 »).
    entrees = sum(bool(re.search(r"[A-Za-zÀ-ÿ]{3,}.*\s\d{1,3}$", l)) for l in lignes)
    return len(lignes) >= 5 and entrees / len(lignes) >= 0.5


def extraire_pages(chemin):
    """Renvoie [(n° de page, texte nettoyé)], sans les en-têtes, pieds de page et sommaires."""
    with fitz.open(chemin) as doc:
        pages = [[l.strip() for l in p.get_text().splitlines()] for p in doc]
    # Une ligne qui revient (au chiffre près) sur au moins la moitié des pages est un en-tête/pied de page.
    repetees = set()
    if len(pages) >= 3:
        compte = Counter(f for lignes in pages for f in {forme(l) for l in lignes if l})
        repetees = {f for f, n in compte.items() if n >= max(2, len(pages) / 2)}
    resultat = []
    for numero, lignes in enumerate(pages, 1):
        gardees = [l for l in lignes if l and forme(l) not in repetees]
        texte = "\n".join(gardees)
        texte = re.sub(r"\.{4,}|…{2,}", " ", texte)        # pointillés des sommaires
        texte = re.sub(r"[ \t ]+", " ", texte).strip()
        if len(texte) >= MIN_CARACTERES and not est_sommaire(texte):
            resultat.append((numero, texte))
    return resultat


def decouper(texte):
    """Découpe le texte d'une page en passages d'environ TAILLE_PASSAGE caractères, ligne par ligne."""
    if len(texte) <= TAILLE_PASSAGE * 1.3:
        return [texte]
    lignes = texte.split("\n")
    passages, courant = [], []
    for ligne in lignes:
        if courant and len("\n".join(courant + [ligne])) > TAILLE_PASSAGE:
            passages.append("\n".join(courant))
            # Chevauchement : on reprend les dernières lignes du passage précédent.
            reprise, n = [], 0
            for l in reversed(courant):
                if n + len(l) > CHEVAUCHEMENT:
                    break
                reprise.insert(0, l)
                n += len(l)
            courant = reprise
        courant.append(ligne)
    if courant:
        passages.append("\n".join(courant))
    # Une ligne géante (paragraphe sans retour à la ligne) : on la coupe aux fins de phrase.
    final = []
    for p in passages:
        while len(p) > TAILLE_PASSAGE * 1.5:
            coupe = max(p.rfind(". ", 0, TAILLE_PASSAGE), TAILLE_PASSAGE // 2)
            final.append(p[:coupe + 1])
            p = p[max(0, coupe + 1 - CHEVAUCHEMENT):]
        final.append(p)
    return final


# Titre de section numéroté : « 2.3.1 Le label », « 1 LES SIGNAUX : »… (pas une phrase ni une question).
TITRE_SECTION = re.compile(r"^(\d{1,2}(?:\.\d{1,2}){0,3})\.?\s+([A-Za-zÀ-ÿ'«\"].{2,90})$")


def suivre_titres(pile, ligne):
    m = TITRE_SECTION.match(ligne)
    if not m or ligne.endswith((".", ",", ";", "?")) or int(m.group(1).split(".")[0]) > 15:
        return
    niveau = m.group(1).count(".") + 1
    del pile[niveau - 1:]
    pile.extend([""] * (niveau - 1 - len(pile)))
    pile.append(f"{m.group(1)} {m.group(2).rstrip(' :')}")


def decouper_document(pages):
    """Découpe toutes les pages et donne à chaque passage sa rubrique : le chemin des titres de section
    en vigueur à son début (ex. « 2 LE BUS FICTIF DEMOBUS › 2.3 Format d'un mot »).
    Utile quand une page commence par « 2.3.1 Le label » sans redire de quoi on parle."""
    pile, resultat = [], []
    for page, contenu in pages:
        for rang, texte in enumerate(decouper(contenu)):
            resultat.append((page, rang, texte, " › ".join(t for t in pile if t)))
            for ligne in texte.split("\n"):
                suivre_titres(pile, ligne)
    return resultat


# --- Indexation ---------------------------------------------------------------------------------

def indexer(source, modele, tout=False):
    dossier = DOSSIER_COURS / source
    if not dossier.is_dir():
        sys.exit(f"Dossier introuvable : {dossier}")
    if modele not in MODELES_EMBEDDING:
        sys.exit(f"Modèle d'embeddings inconnu : {modele} (connus : {', '.join(MODELES_EMBEDDING)})")

    base = ouvrir_base(source, modele)
    meta = dict(base.execute("SELECT cle, valeur FROM meta"))
    if tout or meta.get("reglages") != REGLAGES:
        if meta:
            print("Réglages changés ou --tout : reconstruction complète de l'index.")
        base.close()
        (DOSSIER_INDEX / nom_index(source, modele)).unlink()
        base = ouvrir_base(source, modele)
    base.executemany("INSERT OR REPLACE INTO meta VALUES (?, ?)",
                     [("source", source), ("modele", modele), ("reglages", REGLAGES)])

    pdfs = {str(p.relative_to(dossier)).replace("\\", "/"): p for p in lister_pdf(dossier)}
    connus = dict(base.execute("SELECT fichier, empreinte FROM fichiers"))

    for fichier in set(connus) - set(pdfs):
        supprimer_fichier(base, fichier)
        print(f"  retiré de l'index : {fichier}")

    a_traiter = [(f, p, empreinte(p)) for f, p in pdfs.items()]
    a_traiter = [(f, p, e) for f, p, e in a_traiter if connus.get(f) != e]
    print(f"Source « {source} », modèle {modele} : {len(pdfs)} PDF, {len(a_traiter)} à (ré)indexer.")

    debut = time.perf_counter()
    total_passages = 0
    sans_texte = []
    for n, (fichier, chemin, emp) in enumerate(a_traiter, 1):
        pages = extraire_pages(chemin)
        passages = decouper_document(pages)
        vecteurs = []
        for i in range(0, len(passages), LOT_EMBEDDINGS):
            lot = passages[i:i + LOT_EMBEDDINGS]
            vecteurs.extend(embeddings(modele, [texte_a_vectoriser(fichier, pg, t, rub) for pg, _, t, rub in lot]))
        supprimer_fichier(base, fichier)
        for (page, rang, texte, rubrique), v in zip(passages, vecteurs):
            pid = base.execute(
                "INSERT INTO passages (source, fichier, page, rang, rubrique, texte, vecteur) "
                "VALUES (?, ?, ?, ?, ?, ?, ?)",
                (source, fichier, page, rang, rubrique, texte, v.astype("float32").tobytes())).lastrowid
            base.execute("INSERT INTO passages_mots (rowid, texte) VALUES (?, ?)",
                         (pid, f"{titre_du_cours(fichier)}\n{rubrique}\n{texte}"))
        with fitz.open(chemin) as doc:
            nb_pages = len(doc)
        base.execute("INSERT OR REPLACE INTO fichiers VALUES (?, ?, ?, ?, ?)",
                     (fichier, emp, nb_pages, len(passages), datetime.now().isoformat(timespec="seconds")))
        base.commit()
        total_passages += len(passages)
        print(f"  [{n}/{len(a_traiter)}] {fichier} : {nb_pages} pages, {len(pages)} avec texte, "
              f"{len(passages)} passages", flush=True)
        if not passages:
            sans_texte.append(fichier)

    base.commit()
    if a_traiter:
        decharger_embedding(modele)  # libère la carte graphique pour le modèle de réponse
    if sans_texte:
        print(f"ATTENTION : {len(sans_texte)} PDF sans texte exploitable (schémas seuls ou scan à passer en OCR) :")
        for f in sans_texte:
            print(f"  - {f}")
    nb = base.execute("SELECT COUNT(*), COUNT(DISTINCT fichier) FROM passages").fetchone()
    print(f"Terminé en {time.perf_counter() - debut:.0f} s : {total_passages} passages ajoutés. "
          f"Index : {nb[0]} passages, {nb[1]} PDF -> {DOSSIER_INDEX / nom_index(source, modele)}")


def supprimer_fichier(base, fichier):
    ids = [r[0] for r in base.execute("SELECT id FROM passages WHERE fichier = ?", (fichier,))]
    base.executemany("DELETE FROM passages_mots WHERE rowid = ?", [(i,) for i in ids])
    base.execute("DELETE FROM passages WHERE fichier = ?", (fichier,))
    base.execute("DELETE FROM fichiers WHERE fichier = ?", (fichier,))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Indexe les PDF de cours/<source>/")
    parser.add_argument("source", help="sous-dossier de cours/ (ex. demo, part66)")
    parser.add_argument("--modele", default=EMBEDDING_PAR_DEFAUT, help="modèle d'embeddings Ollama")
    parser.add_argument("--tout", action="store_true", help="reconstruire l'index de zéro")
    args = parser.parse_args()
    indexer(args.source, args.modele, args.tout)
