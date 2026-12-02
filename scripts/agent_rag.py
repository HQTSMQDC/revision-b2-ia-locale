"""Agent de révision local : le modèle décide lui-même des actions avant de répondre.

À côté du service actuel (service_rag.py), qui n'est pas modifié et n'utilise pas ce fichier.

Boucle : le modèle reçoit la question et deux outils, choisit d'en appeler un, lit le résultat, puis recommence
(chercher autrement, convertir un nombre…) jusqu'à pouvoir répondre. Le code garde des garde-fous :
nombre d'étapes limité, au moins une recherche dans les cours avant d'accepter une réponse, et la question d'origine
toujours incluse dans la 1re recherche (la reformulation du modèle peut perdre des pages).

Usage :
  python scripts/agent_rag.py "Convertis 101101101101 en hexadécimal en expliquant la méthode"
  python scripts/agent_rag.py "question" --source demo part66 --json trace.json
"""

import argparse
import json
import re
import sys
import time
import urllib.request

from rag_commun import (EMBEDDING_PAR_DEFAUT, LLM_PAR_DEFAUT, OLLAMA, REGLE_CITATION, REGLE_FORMULES, TEMPERATURE,
                        Index, nom_affiche, reparer_citations, sait_reflechir)

# Plus grand que le service (8192) : les résultats de plusieurs recherches s'additionnent dans la conversation.
# Ollama recharge le modèle quand cette taille change (service <-> agent).
NUM_CTX_AGENT = 16384
ETAPES_MAXIMUM = 6          # appels au modèle ; au dernier, les outils sont retirés : il doit répondre
RECHERCHES_MAXIMUM = 3
EXTRAITS_RELANCE = 5        # passages NOUVEAUX apportés par une relance (+ pages voisines), pour ménager le contexte
# Formules par lesquelles une réponse avoue qu'il lui manque quelque chose : déclenchent l'auto-contrôle.
MANQUE_AVOUE = re.compile(r"je ne sais pas|non (détaillé|précisé|indiqué|mentionné|fourni)|"
                          r"ne (précise|fournit|donne|détaille|mentionne|figure|permet)\w* pas|sans (toutefois )?(en )?(donner|préciser)",
                          re.IGNORECASE)
DEMANDE_CONTROLE = ("Contrôle avant envoi : ta réponse signale des éléments manquants. Appelle chercher_dans_les_cours "
                    "avec une requête courte ciblée sur eux (nomme le système ou la notion), puis redonne la réponse "
                    "complète à la question de départ. Ce qui reste introuvable doit rester signalé comme manquant.")

RAPPEL_RELANCE = ("\n\n---\nAvant de répondre : chaque élément demandé est-il couvert par ces extraits ? S'il en manque "
                  "un et qu'il te reste une recherche, relance-la en ciblant cet élément précis.")

PROMPT_AGENT = f"""Tu es un agent de révision pour un technicien avionique qui prépare la licence EASA Part-66 B2.
Tu disposes d'outils. À chaque étape, décide : appeler un outil, ou donner la réponse finale.
Règles impératives :
1. Réponds toujours en français.
2. Pour tout ce qui relève du cours, cherche avec chercher_dans_les_cours et appuie-toi UNIQUEMENT sur les extraits obtenus. N'ajoute aucune connaissance extérieure.
3. Si les extraits ne couvrent qu'une partie de la question, relance une recherche avec d'autres mots, ciblée sur ce qui manque. Ne relance pas si tu as déjà ce qu'il faut.
4. Pour toute conversion entre binaire, octal, décimal et hexadécimal, appelle convertir_base et recopie son résultat. Ne calcule jamais de tête. La méthode, elle, s'explique d'après le cours.
5. {REGLE_CITATION} Un résultat de convertir_base ne se cite pas : indique « (calcul vérifié) ».
6. Si la question contient une affirmation que les extraits contredisent, commence par la corriger en citant la source.
7. Si, après tes recherches, les extraits ne permettent pas du tout de répondre, réponds seulement : « Je ne sais pas : ce point ne figure pas dans les extraits du cours. » S'ils répondent en partie, donne ce qu'ils contiennent et précise ce qui manque.
8. {REGLE_FORMULES}
Sois clair et structuré, sans phrases inutiles."""

OUTILS = [
    {"type": "function", "function": {
        "name": "chercher_dans_les_cours",
        "description": "Cherche dans les PDF de cours et renvoie des extraits avec leur étiquette SOURCE.",
        "parameters": {"type": "object", "required": ["requete"], "properties": {
            "requete": {"type": "string", "description": "Ce qu'on cherche, en français, avec les termes techniques"}}},
    }},
    {"type": "function", "function": {
        "name": "convertir_base",
        "description": "Convertit exactement un nombre entier positif d'une base à une autre (2, 8, 10 ou 16).",
        "parameters": {"type": "object", "required": ["nombre", "base_depart", "base_arrivee"], "properties": {
            "nombre": {"type": "string", "description": "Les chiffres du nombre, ex. 101101 ou B6D"},
            "base_depart": {"type": "integer", "enum": [2, 8, 10, 16]},
            "base_arrivee": {"type": "integer", "enum": [2, 8, 10, 16]}}},
    }},
]

CHIFFRES = "0123456789ABCDEF"


def ecrire_en_base(valeur, base):
    chiffres = ""
    while True:
        valeur, reste = divmod(valeur, base)
        chiffres = CHIFFRES[reste] + chiffres
        if not valeur:
            return chiffres


def convertir_base(nombre, base_depart, base_arrivee):
    """Conversion faite par le code, avec le détail des groupes de bits quand il existe."""
    base_depart, base_arrivee = int(base_depart), int(base_arrivee)
    if base_depart not in (2, 8, 10, 16) or base_arrivee not in (2, 8, 10, 16):
        return "Erreur : bases acceptées 2, 8, 10 et 16."
    propre = str(nombre).replace(" ", "").upper()
    if not propre or any(c not in CHIFFRES[:base_depart] for c in propre):
        return f"Erreur : « {nombre} » n'est pas un entier positif écrit en base {base_depart}."
    valeur = int(propre, base_depart)
    resultat = ecrire_en_base(valeur, base_arrivee)
    lignes = [f"{propre} (base {base_depart}) = {resultat} (base {base_arrivee})"]
    binaire = ecrire_en_base(valeur, 2)
    groupes_de = {8: 3, 16: 4}
    if base_depart == 2 and base_arrivee in groupes_de:
        n = groupes_de[base_arrivee]
        complet = propre.zfill(-(-len(propre) // n) * n)
        lignes.append("Groupes de " + f"{n} bits depuis la droite : " + ", ".join(
            f"{complet[i:i + n]} = {CHIFFRES[int(complet[i:i + n], 2)]}" for i in range(0, len(complet), n)))
    elif base_arrivee == 2 and base_depart in groupes_de:
        n = groupes_de[base_depart]
        lignes.append(f"Chaque chiffre devient {n} bits : "
                      + ", ".join(f"{c} = {int(c, base_depart):0{n}b}" for c in propre))
    elif {base_depart, base_arrivee} == {8, 16}:
        lignes.append(f"Passage par le binaire : {binaire}")
    lignes.append(f"Valeur en décimal : {valeur}")
    return "\n".join(lignes)


class Agent:
    def __init__(self, sources=("demo",), modele=LLM_PAR_DEFAUT, journal=None):
        self.index = [Index(s, EMBEDDING_PAR_DEFAUT) for s in sources]
        self.modele = modele
        self.journal = journal or (lambda message: None)

    def chercher(self, requete):
        """1re recherche : celle du service sur la question d'origine, complétée par la requête du modèle.
        Relances : la requête du modèle seule. Seuls les passages nouveaux lui sont renvoyés."""
        premiere = not self.requetes
        self.requetes.append(requete)
        nouveaux = []
        for index in self.index:
            if premiere:
                trouves = index.extraits(self.question)
                if requete != self.question:
                    trouves += index.rechercher(requete, k=EXTRAITS_RELANCE)
            else:
                deja = {ident for source, ident in self.passages if source == index.source}
                inedits = [p for p in index.rechercher(requete, k=20) if p["id"] not in deja][:EXTRAITS_RELANCE]
                trouves = index.ajouter_pages_voisines(inedits)
            for p in trouves:
                cle = (p["source"], p["id"])
                if cle not in self.passages:
                    self.passages[cle] = p
                    nouveaux.append(p)
        self.journal(f"   → {len(nouveaux)} nouvel(s) extrait(s) : "
                     + ", ".join(sorted({f"{nom_affiche(p['fichier'])} p.{p['page']}" for p in nouveaux})))
        if not nouveaux:
            return "Aucun nouvel extrait : cette recherche ne trouve rien de plus que les précédentes."
        return "\n\n".join(
            f"SOURCE : [{nom_affiche(p['fichier'])}, p. {p['page']}]"
            + (f"\nRubrique : {p['rubrique']}" if p.get("rubrique") else "") + f"\n{p['texte']}"
            for p in sorted(nouveaux, key=lambda p: (p["fichier"], p["page"], p["id"]))) + RAPPEL_RELANCE

    def executer(self, nom, arguments):
        try:
            if nom == "chercher_dans_les_cours":
                if len(self.requetes) >= RECHERCHES_MAXIMUM:
                    return "Limite de recherches atteinte : réponds avec les extraits déjà obtenus."
                return self.chercher(str(arguments["requete"]))
            if nom == "convertir_base":
                resultat = convertir_base(**arguments)
                self.journal("   → " + resultat.splitlines()[0])
                return resultat
            return f"Erreur : outil inconnu « {nom} »."
        except (KeyError, TypeError, ValueError) as e:  # arguments mal formés par le modèle
            return f"Erreur dans les arguments : {e}"

    def appeler_modele(self, messages, avec_outils):
        corps = {"model": self.modele, "messages": messages, "stream": False,
                 "options": {"num_ctx": NUM_CTX_AGENT, "temperature": TEMPERATURE, "seed": 42, "num_predict": 2000}}
        if avec_outils:
            corps["tools"] = OUTILS
        if sait_reflechir(self.modele):
            corps["think"] = False
        requete = urllib.request.Request(OLLAMA + "/api/chat", data=json.dumps(corps).encode(),
                                         headers={"Content-Type": "application/json"})
        with urllib.request.urlopen(requete, timeout=1800) as r:
            return json.loads(r.read())

    def repondre(self, question):
        """Déroule la boucle et renvoie la réponse, la trace des actions et les mesures."""
        self.question, self.passages, self.requetes, actions = question, {}, [], []
        messages = [{"role": "system", "content": PROMPT_AGENT}, {"role": "user", "content": question}]
        debut = time.perf_counter()
        contexte_maximum, controle_fait = 0, False
        for etape in range(1, ETAPES_MAXIMUM + 1):
            retour = self.appeler_modele(messages, avec_outils=etape < ETAPES_MAXIMUM)
            contexte_maximum = max(contexte_maximum, retour.get("prompt_eval_count", 0))
            message = retour["message"]
            appels = message.get("tool_calls") or []
            if not appels and (self.requetes or etape == ETAPES_MAXIMUM):
                if (not controle_fait and etape < ETAPES_MAXIMUM - 1 and len(self.requetes) < RECHERCHES_MAXIMUM
                        and MANQUE_AVOUE.search(message.get("content", ""))):
                    self.journal("Auto-contrôle : la réponse signale un manque, demande d'une recherche ciblée")
                    controle_fait = True
                    brouillon, recherches_avant = message, len(self.requetes)
                    messages += [message, {"role": "user", "content": DEMANDE_CONTROLE}]
                    continue
                if controle_fait and len(self.requetes) == recherches_avant:
                    message = brouillon  # contrôle sans nouvelle recherche : on garde la réponse complète d'avant
                break
            if not appels:
                # Garde-fou : réponse donnée sans avoir ouvert le cours → on impose la recherche et on redemande.
                self.journal("Étape forcée : recherche dans les cours (le modèle voulait répondre sans consulter)")
                appels = [{"function": {"name": "chercher_dans_les_cours", "arguments": {"requete": question}}}]
                message = {"role": "assistant", "content": "", "tool_calls": appels}
            messages.append(message)
            for appel in appels:
                nom, arguments = appel["function"]["name"], appel["function"].get("arguments") or {}
                self.journal(f"Étape {etape} : {nom}({json.dumps(arguments, ensure_ascii=False)})")
                actions.append({"etape": etape, "outil": nom, "arguments": arguments})
                messages.append({"role": "tool", "tool_name": nom, "content": self.executer(nom, arguments)})
        passages = list(self.passages.values())
        reponse, reparations = reparer_citations(message.get("content", "").strip(), passages)
        return {"question": question, "reponse": reponse, "actions": actions, "reparations": reparations,
                "extraits": [{"fichier": nom_affiche(p["fichier"]), "page": p["page"]} for p in passages],
                "contexte_maximum_tokens": contexte_maximum, "duree_totale_s": round(time.perf_counter() - debut, 1)}


def main():
    p = argparse.ArgumentParser(description="Agent de révision local")
    p.add_argument("question")
    p.add_argument("--source", nargs="+", default=["demo"], help="index à interroger")
    p.add_argument("--modele", default=LLM_PAR_DEFAUT)
    p.add_argument("--json", help="enregistrer la trace complète dans ce fichier")
    args = p.parse_args()

    agent = Agent(args.source, args.modele, journal=lambda m: print(m, flush=True))
    resultat = agent.repondre(args.question)
    print("\n" + resultat["reponse"])
    print(f"\n[{len(resultat['actions'])} action(s) | {len(resultat['extraits'])} extraits | contexte max "
          f"{resultat['contexte_maximum_tokens']} tokens | {resultat['duree_totale_s']} s]")
    for reparation in resultat["reparations"]:
        print(f"[citation réparée : {reparation}]")
    if args.json:
        with open(args.json, "w", encoding="utf-8") as f:
            json.dump(resultat, f, ensure_ascii=False, indent=2)


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
