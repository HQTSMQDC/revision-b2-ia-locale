"""Pose une question au RAG : recherche des extraits dans l'index, puis réponse du modèle avec citations.

Usage :
  python scripts/interroger.py "Comment est composé un mot DEMOBUS ?"
  python scripts/interroger.py "..." --modele ministral-3:8b-instruct-2512-q4_K_M --voir-extraits
  python scripts/interroger.py "..." --source demo part66      (plusieurs index à la fois)
  python scripts/interroger.py "question" --corriger "ma réponse rédigée"   (correction de réponse)
"""

import argparse
import sys

from rag_commun import EMBEDDING_PAR_DEFAUT, LLM_PAR_DEFAUT, MODE_RECHERCHE, Index, appeler_get, nom_affiche, repondre


def extraits_multi(question, sources, embedding, mode=MODE_RECHERCHE):
    # Avec plusieurs sources, chaque index fournit ses propres extraits (le contexte grossit d'autant).
    resultats = []
    for source in sources:
        resultats += Index(source, embedding).extraits(question, mode=mode)
    return resultats


def main():
    p = argparse.ArgumentParser(description="Question au RAG local")
    p.add_argument("question")
    p.add_argument("--modele", default=LLM_PAR_DEFAUT, help="modèle de réponse Ollama")
    p.add_argument("--source", nargs="+", default=["demo"], help="index à interroger")
    p.add_argument("--embedding", default=EMBEDDING_PAR_DEFAUT)
    p.add_argument("--mode", choices=["sens", "hybride"], default=MODE_RECHERCHE, help="type de recherche")
    p.add_argument("--voir-extraits", action="store_true", help="afficher le texte des extraits")
    p.add_argument("--corriger", metavar="REPONSE", help="réponse rédigée à corriger (au lieu de répondre)")
    args = p.parse_args()

    passages = extraits_multi(args.question, args.source, args.embedding, args.mode)
    print("Extraits retenus (dans l'ordre du cours) :")
    for i, r in enumerate(passages, 1):
        origine = "page voisine" if r.get("voisin") else f"proximité {r['similarite']}"
        print(f"  {i}. [{r['source']}] {nom_affiche(r['fichier'])}, p. {r['page']} ({origine})")
        if args.voir_extraits:
            print("     " + r["texte"][:500].replace("\n", "\n     "))
    print(f"\n{'Correction' if args.corriger else 'Réponse'} de {args.modele} :\n")
    mesures = repondre(args.modele, args.question, passages, reponse_eleve=args.corriger,
                       afficher=lambda t: (sys.stdout.write(t), sys.stdout.flush()))
    print(f"\n\n[1er mot : {mesures['premier_mot_s']} s (dont chargement {mesures['chargement_s']} s) | "
          f"lecture : {mesures['tokens_question']} tokens à {mesures['lecture_tok_s']} tok/s | "
          f"réponse : {mesures['tokens_reponse']} tokens à {mesures['generation_tok_s']} tok/s]")
    for reparation in mesures["reparations"]:
        print(f"[citation réparée : {reparation}]")
    for m in appeler_get("/api/ps").get("models", []):
        print(f"[en mémoire : {m['name']} — {m['size'] // 2**20} Mio dont {m['size_vram'] // 2**20} Mio sur GPU]")


if __name__ == "__main__":
    main()
