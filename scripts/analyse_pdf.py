"""Analyse des PDF : lesquels ont du vrai texte, lesquels sont des scans (images) à passer en OCR.

Pour chaque page on regarde :
  - le nombre de caractères de texte extractible ;
  - la part de la page couverte par des images ;
  - si le texte ressemble à du français lisible (pour repérer les polices mal encodées).
Une page est « scan » si elle a très peu de texte et une grande image.
Une page est « image » si elle a peu de texte et une image notable (schéma, tableau en image…) :
son contenu visuel n'est pas lu par le RAG ; à vérifier s'il contient du texte utile.

Usage : python scripts/analyse_pdf.py [dossier]   (par défaut : cours/)
"""

import re
import sys
from pathlib import Path

import fitz  # PyMuPDF

RACINE = Path(__file__).resolve().parent.parent
MIN_CARACTERES = 50       # en dessous : page considérée sans texte
MIN_COUVERTURE_IMAGE = 0.5  # au-dessus : la page est surtout une image
PEU_DE_TEXTE = 300        # page « image » : moins de texte que ça…
COUVERTURE_NOTABLE = 0.3  # …et au moins cette part de la page en image
LETTRES_FR = re.compile(r"[A-Za-zÀ-ÿ]")


def est_fichier_mac(chemin):
    return chemin.name.startswith("._") or chemin.name == ".DS_Store"


def lister_pdf(dossier):
    return sorted(p for p in dossier.rglob("*.pdf") if not est_fichier_mac(p))


def analyser_page(page):
    texte = page.get_text()
    nb = len(texte.strip())
    surface = abs(page.rect)
    couverture = 0.0
    for info in page.get_image_info():
        r = fitz.Rect(info["bbox"]) & page.rect
        couverture += abs(r) / surface if surface else 0
    lettres = len(LETTRES_FR.findall(texte))
    lisible = lettres / max(1, len(texte.replace(" ", "").replace("\n", ""))) if nb else 0
    return {
        "caracteres": nb,
        "couverture_image": min(couverture, 1.0),
        "part_lettres": lisible,
        "scan": nb < MIN_CARACTERES and couverture >= MIN_COUVERTURE_IMAGE,
        "vide": nb < MIN_CARACTERES and couverture < MIN_COUVERTURE_IMAGE,
        "image": MIN_CARACTERES <= nb < PEU_DE_TEXTE and couverture >= COUVERTURE_NOTABLE,
    }


def analyser(chemin):
    with fitz.open(chemin) as doc:
        pages = [analyser_page(p) for p in doc]
    n = len(pages)
    scans = sum(p["scan"] for p in pages)
    vides = sum(p["vide"] for p in pages)
    texte = [p for p in pages if not p["scan"] and not p["vide"]]
    lisible = sum(p["part_lettres"] for p in texte) / len(texte) if texte else 0
    if scans == n:
        verdict = "SCAN complet -> OCR"
    elif scans:
        verdict = f"MIXTE ({scans} pages scannées) -> OCR de ces pages"
    elif texte and lisible < 0.6:
        verdict = "TEXTE DOUTEUX (encodage ?) -> à vérifier"
    else:
        verdict = "texte OK"
    pages_image = [i + 1 for i, p in enumerate(pages) if p["image"]]
    return {"pages": n, "scans": scans, "vides": vides, "lisible": lisible, "verdict": verdict,
            "pages_image": pages_image}


def main():
    dossier = Path(sys.argv[1]) if len(sys.argv) > 1 else RACINE / "cours"
    total_pages = total_image = 0
    for chemin in lister_pdf(dossier):
        a = analyser(chemin)
        total_pages += a["pages"]
        total_image += len(a["pages_image"])
        print(f"{a['verdict']:<40} {a['pages']:>3} p. | scans {a['scans']:>3} | vides {a['vides']:>2} "
              f"| lettres {a['lisible']:.0%} | pages image {a['pages_image'] or '-'} | {chemin.relative_to(dossier)}")
    print(f"\nTotal : {total_pages} pages, dont {total_image} pages « image » (schéma ou tableau en image).")


if __name__ == "__main__":
    main()
