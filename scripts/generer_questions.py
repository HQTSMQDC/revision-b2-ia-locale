"""Création de questions de révision par l'IA LOCALE (Ollama) : rien ne quitte le PC.

Pour chaque page demandée :
  1. rédaction : le modèle propose des questions avec, pour chacune, une phrase recopiée de la page ;
  2. relecture à l'aveugle : un second appel reçoit la page et les 3 réponses SANS savoir laquelle est prévue juste,
     et dit lesquelles sont vraies d'après le cours. La question n'est gardée que s'il trouve la même, et elle seule ;
  3. contrôles de banque_questions.py (preuve présente dans la page, doublons, recherche) et enregistrement
     « à valider ». La validation reste faite par l'utilisateur.

Limites : seul le texte des pages est lu (pas les schémas).

Usage (depuis la racine du projet) :
  python scripts/generer_questions.py "Nom du cours" 12-16 --module M5 [--par-page 2] [--modele …]
"""

import argparse
import functools
import json
import random
import re
import sys
import tempfile
import time
from pathlib import Path

import banque_questions as banque
from indexer import extraire_pages, suivre_titres
from rag_commun import LLM_PAR_DEFAUT, NUM_CTX, appeler, sait_reflechir

TEXTE_MINIMUM = 250  # caractères : en dessous, la page n'a pas assez de matière pour une question

CONSIGNE_REDACTEUR = """Tu rédiges des questions d'examen Part-66 B2 à partir d'UNE page de cours.
Règles impératives :
1. En français, uniquement d'après le texte de la page. Aucune connaissance extérieure, explications comprises.
2. « preuve » : UNE phrase recopiée mot pour mot de la page, qui justifie à elle seule la bonne réponse.
3. La question se comprend seule, des mois plus tard : nomme le système ou la notion. Jamais « ce cours », « la page », « le schéma », « ci-dessus ».
4. QCM : une bonne réponse et deux fausses, plausibles, de même nature et de longueur proche (la bonne ne doit pas être la plus détaillée : raccourcis-la). Les fausses doivent être réellement fausses d'après le cours, pas seulement absentes. Ni « toutes les réponses » ni « aucune ».
5. Pas de question sur le contenu administratif (référence, version, objectifs, sommaire) ni de formulation négative.
6. « explication » : 2 ou 3 phrases pour un élève qui s'est trompé : pourquoi la bonne réponse est juste, et pourquoi chacune des deux autres est fausse. Ne recopie pas la preuve, n'écris pas « Preuve : ». Les réponses seront mélangées : désigne chacune par son contenu, jamais par sa place ni par une lettre.
7. Si la page ne contient pas assez de faits sûrs, renvoie moins de questions, voire aucune."""

CONSIGNE_RELECTEUR = """Tu es le relecteur d'un examen. On te donne une page de cours, une question et trois propositions A, B, C.
Pour chaque proposition, décide d'après le texte de la page seul si elle répond correctement à la question.
« justes » : la liste des lettres des propositions correctes (elle peut être vide, ou en contenir plusieurs).
« comprehensible » : false si la question ne se comprend pas sans avoir la page sous les yeux."""


# Une explication qui désigne une réponse par sa place devient fausse après le mélange.
RENVOI_DE_PLACE = re.compile(
    r"\b(premi[eè]re?|seconde?|deuxième|troisième|derni[eè]re?)\s+(choix|option|proposition|réponse|distracteur)"
    r"|\b(choix|option|proposition|réponse)\s+[ABC]\b|\b(les|la) (deux )?autres? (choix|options?|propositions?) (est|sont) (la|les) premi",
    re.IGNORECASE)
CONSIGNE_EXPLICATION = """Réécris cette explication de QCM en 2 ou 3 phrases, en français, sans rien ajouter. Les réponses sont
mélangées : désigne chacune par son contenu, jamais par sa place (« premier choix »…) ni par une lettre."""


def objet(**proprietes):
    return {"type": "object", "properties": proprietes, "required": list(proprietes)}


TEXTE = {"type": "string"}
LISTE = {"type": "array", "items": TEXTE}
DIFFICULTE = {"type": "string", "enum": list(banque.DIFFICULTES)}
FORMAT_QCM = objet(questions={"type": "array", "items": objet(
    question=TEXTE, bonne=TEXTE, fausses={**LISTE, "minItems": 2, "maxItems": 2}, explication=TEXTE, preuve=TEXTE,
    difficulte=DIFFICULTE)})
FORMAT_REDACTION = objet(question=TEXTE, reponse_attendue=TEXTE, points_cles={**LISTE, "minItems": 3, "maxItems": 6},
                         preuve=TEXTE, difficulte=DIFFICULTE)
CONSIGNE_DEVELOPPEMENT = """Tu rédiges une question à développer d'examen Part-66 B2 (module 7) à partir d'UNE page de cours.
En français, uniquement d'après la page. La question est une synthèse : elle commence par « Expliquez », « Décrivez » ou
« Comparez », porte sur plusieurs faits de la page et se comprend seule. « reponse_attendue » : 5 à 10 lignes.
« points_cles » : 3 à 6 éléments vérifiables dans la page. « preuve » : une phrase recopiée mot pour mot de la page."""
FORMAT_RELECTURE = objet(justes={"type": "array", "items": {"type": "string", "enum": ["A", "B", "C"]}},
                         comprehensible={"type": "boolean"})


def demander(modele, consigne, message, format_, temperature):
    """Un appel au modèle local, réponse imposée au format JSON donné."""
    corps = {"model": modele, "stream": False, "format": format_,
             "messages": [{"role": "system", "content": consigne}, {"role": "user", "content": message}],
             "options": {"num_ctx": NUM_CTX, "temperature": temperature, "num_predict": 3000}}
    if sait_reflechir(modele):
        corps["think"] = False
    return json.loads(appeler("/api/chat", corps)["message"]["content"])


def relire(modele, page_texte, q):
    """Relecture à l'aveugle d'un QCM. Renvoie la raison du rejet, ou None."""
    choix = [q["bonne"], *q["fausses"]]
    random.Random(q["question"] + "relecture").shuffle(choix)
    lettres = "ABC"
    message = (f"PAGE DE COURS :\n{page_texte}\n\n---\nQUESTION : {q['question']}\n"
               + "\n".join(f"{l}. {c}" for l, c in zip(lettres, choix)))
    avis = demander(modele, CONSIGNE_RELECTEUR, message, FORMAT_RELECTURE, temperature=0.0)
    attendue = lettres[choix.index(q["bonne"])]
    if not avis["comprehensible"]:
        return "le relecteur ne comprend pas la question sans la page"
    if sorted(set(avis["justes"])) != [attendue]:
        trouve = ", ".join(f"« {choix[lettres.index(l)][:60]} »" for l in avis["justes"]) or "aucune"
        return f"le relecteur juge juste : {trouve} (prévu : « {q['bonne'][:60]} »)"
    return None


def chapitres_par_page(textes):
    """Pour chaque page : [(titre de chapitre en vigueur, ligne normalisée)]. Le chapitre = titre de 1er niveau."""
    pile, resultat = [], {}
    for n, texte in sorted(textes.items()):
        resultat[n] = []
        for ligne in texte.split("\n"):
            suivre_titres(pile, ligne)
            resultat[n].append((pile[0] if pile else "", banque.normaliser(ligne)))
    return resultat


def chapitre_de(preuve, lignes):
    """Chapitre en vigueur là où commence la preuve (une page peut changer de chapitre en cours de route)."""
    entier, debuts = "", []
    for chapitre, ligne in lignes:
        debuts.append((len(entier), chapitre))
        entier += ligne + " "
    position = max(0, entier.find(banque.normaliser(preuve)[:30]))
    return next((c for d, c in reversed(debuts) if d <= position), "")


@functools.cache
def casse_normale(modele, titre):
    """« LE BUS DE DONNÉES XYZ » -> « Le bus de données XYZ » : le modèle sait reconnaître les sigles.
    Sa proposition n'est gardée que si seules les majuscules ont changé."""
    propose = demander(modele, "Récris ce titre en casse normale française : majuscule au début, sigles et noms de systèmes "
                       "laissés en majuscules. Ne change aucun mot.", titre, objet(titre=TEXTE), temperature=0.0)["titre"]
    return propose.strip() if propose.strip().casefold() == titre.casefold() else titre


def nom_chapitre(modele, titre, titre_cours, existants):
    """Titre de section sans son numéro, en casse normale. Un chapitre déjà dans la banque garde exactement son nom."""
    nom = re.sub(r"^[\d.]+\s*", "", titre).strip()
    if not nom:
        return titre_cours
    deja = next((e for e in existants if e.casefold() == nom.casefold()), None)
    return deja or (casse_normale(modele, nom) if nom.isupper() else nom)


def generer(args):
    chemin = banque.trouver_pdf(args.cours, args.source)
    source, fichier = banque.decrire(chemin)
    textes = dict(extraire_pages(chemin))
    lignes_par_page = chapitres_par_page(textes)
    _, textes_nb = banque.textes_bruts(chemin)
    pages = banque.lire_plage(args.pages, textes_nb)
    _, existante = banque.charger_banque(source, fichier)
    module = existante.get("module") or banque.lire_module(args.module)
    if not module:
        banque.erreur("module manquant : ajoute --module M5 (par exemple)")
    titre = banque.titre_du_cours(fichier)
    deja = [q["question"] for q in existante["questions"]]
    existants = [q["chapitre"] for q in existante["questions"] if q.get("chapitre")]

    def chapitre_pour(page, preuve):
        return args.chapitre or nom_chapitre(args.modele, chapitre_de(preuve, lignes_par_page[page]), titre, existants)

    questions, ecartees, debut = [], [], time.perf_counter()
    for n in pages:
        texte = textes.get(n, "")
        if len(texte) < TEXTE_MINIMUM:
            print(f"p. {n} : pas assez de texte, ignorée", flush=True)
            continue
        rubrique = lignes_par_page[n][0][0] or "(non précisée)"
        message = (f"COURS : {titre}\nCHAPITRE EN HAUT DE PAGE : {rubrique}\n\nPAGE DE COURS :\n{texte}\n\n---\n"
                   f"Rédige au plus {args.par_page} question(s) à choix multiple sur cette page.")
        if deja:
            message += "\nQuestions déjà créées, à ne pas refaire :\n" + "\n".join(f"- {e}" for e in deja[-30:])
        gardees = 0
        try:
            proposees = demander(args.modele, CONSIGNE_REDACTEUR, message, FORMAT_QCM, temperature=0.4)["questions"]
            for q in proposees[:args.par_page]:
                ok, detail = banque.preuve_trouvee(q["preuve"], texte)
                raison = f"preuve {detail}" if not ok else relire(args.modele, texte, q)
                if not raison and RENVOI_DE_PLACE.search(q["explication"]):
                    q["explication"] = demander(
                        args.modele, CONSIGNE_EXPLICATION,
                        f"QUESTION : {q['question']}\nBONNE : {q['bonne']}\nFAUSSES : {' / '.join(q['fausses'])}\n"
                        f"EXPLICATION : {q['explication']}", objet(explication=TEXTE), temperature=0.0)["explication"]
                    if RENVOI_DE_PLACE.search(q["explication"]):
                        raison = "l'explication désigne les réponses par leur place"
                if raison:
                    ecartees.append((n, q["question"], raison))
                    continue
                questions.append({"type": "qcm", "page": n, "chapitre": chapitre_pour(n, q["preuve"]),
                                  "difficulte": q["difficulte"], "question": q["question"], "bonne": q["bonne"], "fausses": q["fausses"],
                                  "explication": q["explication"], "preuves": [q["preuve"]]})
                deja.append(q["question"])
                gardees += 1
            if module in banque.MODULES_REDACTION:
                demande = f"COURS : {titre}\n\nPAGE DE COURS :\n{texte}"
                q = demander(args.modele, CONSIGNE_DEVELOPPEMENT, demande, FORMAT_REDACTION, temperature=0.4)
                questions.append({"type": "redaction", "page": n, "chapitre": chapitre_pour(n, q["preuve"]),
                                  "difficulte": q["difficulte"], "question": q["question"], "reponse_attendue": q["reponse_attendue"],
                                  "points_cles": q["points_cles"], "preuves": [q["preuve"]]})
        except (json.JSONDecodeError, KeyError) as e:  # réponse tronquée ou mal formée
            print(f"p. {n} : réponse du modèle illisible ({type(e).__name__}), page à relancer", flush=True)
        print(f"p. {n} : {gardees} QCM retenu(s)", flush=True)

    print(f"\nRédaction et relecture : {time.perf_counter() - debut:.0f} s ({args.modele})")
    for n, enonce, raison in ecartees:
        print(f"  écartée p. {n} : « {enonce[:70]} » : {raison}")
    if not questions:
        print("Aucune question retenue.")
        return
    brouillon = {"fichier": fichier, "source": source, "module": module, "chapitre": titre, "pages_traitees": pages,
                 "questions": questions}
    with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
        json.dump(brouillon, f, ensure_ascii=False, indent=2)
    try:
        banque.commande_ajouter(argparse.Namespace(brouillon=f.name, sans_rag=args.sans_rag))
    finally:
        Path(f.name).unlink()
    print("\nQuestions enregistrées « à valider ». Relis le fichier .md, puis :\n"
          f"  python scripts/banque_questions.py statut \"{titre}\" valider 1,3   (ou rejeter)")


def main():
    p = argparse.ArgumentParser(description="Questions de révision créées par l'IA locale")
    p.add_argument("cours", help="nom (ou morceau du nom) du PDF")
    p.add_argument("pages", help="ex. 12-16 ou 3,5,8-10")
    p.add_argument("--source", help="sous-dossier de cours/ (si le nom du cours est ambigu)")
    p.add_argument("--module", help="module Part-66, obligatoire pour un cours sans banque")
    p.add_argument("--chapitre", help="nom de chapitre imposé (sinon : titre de section de la page)")
    p.add_argument("--par-page", type=int, default=2, help="nombre maximal de QCM par page")
    p.add_argument("--modele", default=LLM_PAR_DEFAUT, help="modèle Ollama")
    p.add_argument("--sans-rag", action="store_true", help="ne pas vérifier la recherche de l'IA")
    generer(p.parse_args())


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
