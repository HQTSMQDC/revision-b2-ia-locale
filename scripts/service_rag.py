"""Service RAG pour l'appli Android : reçoit une question, cherche dans les cours, renvoie la réponse de Gemma.

Écoute UNIQUEMENT sur 127.0.0.1:8000. Le téléphone y accède par Tailscale (« tailscale serve »), jamais par le
réseau local. Ollama reste lui aussi sur 127.0.0.1.

Routes :
  GET  /          page de test à ouvrir dans le navigateur du téléphone (page_service.html)
  GET  /sante     état : modèle, sources indexées, Ollama joignable
  POST /question  corps JSON : {"question": "...", "sources": ["demo"], "reponse_eleve": "…", "flux": true}
                  (sources, reponse_eleve et flux sont facultatifs ; reponse_eleve = mode correction)
    flux = true (défaut) : NDJSON, une ligne JSON par événement :
        {"type": "extraits", "extraits": [{"source", "fichier", "chemin", "page", "rubrique"}, …]}
        {"type": "texte", "texte": "morceau de réponse"}                           (répété)
        {"type": "fin", "reponse": "…", "citations_reparees": […], "mesures": {…}}
        {"type": "erreur", "message": "…"}                                          (en cas de problème)
    flux = false : un seul objet JSON {"reponse", "extraits", "citations_reparees", "mesures"}
  GET  /banque    questions de révision VALIDÉES, pour le bouton « Mettre à jour les questions » de l'appli :
                  {"format", "sources", "nb_questions", "cours": [banque d'un cours, questions validées seules]}
                  (sources = SOURCES_PAR_DEFAUT, comme les réponses ; ?source=demo pour en choisir une autre)

Usage : python scripts/service_rag.py [--journal fichier.log]
  Au démarrage de Windows, un raccourci du dossier Démarrage le lance sans fenêtre (pythonw) avec
  --journal journaux/service_rag.log : les messages du service vont alors dans ce fichier.
"""

import argparse
import copy
import json
import sys
import queue
import re
import threading
from pathlib import Path

import uvicorn
from starlette.applications import Starlette
from starlette.concurrency import run_in_threadpool
from starlette.responses import HTMLResponse, JSONResponse, StreamingResponse
from starlette.routing import Route
from uvicorn.config import LOGGING_CONFIG

from banque_questions import FORMAT as FORMAT_BANQUE, banque_pour_appli
from rag_commun import (DOSSIER_INDEX, EMBEDDING_PAR_DEFAUT, LLM_PAR_DEFAUT, Index, appeler_get, nom_affiche,
                        nom_index, repondre)

HOTE, PORT = "127.0.0.1", 8000
SOURCES_PAR_DEFAUT = ["demo"]
LONGUEUR_MAX = 4000  # caractères, pour la question comme pour la réponse à corriger
MESURES = ("premier_mot_s", "chargement_s", "tokens_question", "lecture_tok_s", "tokens_reponse",
           "generation_tok_s", "duree_totale_s")

_index = {}                        # source -> (date du fichier, Index)
_verrou_index = threading.Lock()
_verrou_modele = threading.Lock()  # une génération à la fois : la carte graphique ne se partage pas


class RequeteInvalide(ValueError):
    pass


def index_de(source):
    """Index d'une source, rechargé tout seul si indexer.py l'a reconstruit depuis."""
    chemin = DOSSIER_INDEX / nom_index(source, EMBEDDING_PAR_DEFAUT)
    if not chemin.exists():
        raise RequeteInvalide(f"source non indexée : {source}")
    date = chemin.stat().st_mtime
    with _verrou_index:
        if source not in _index or _index[source][0] != date:
            _index[source] = (date, Index(source, EMBEDDING_PAR_DEFAUT))
        return _index[source][1]


def lire_demande(corps):
    if not isinstance(corps, dict):
        raise RequeteInvalide("le corps doit être un objet JSON")
    question = corps.get("question")
    if not isinstance(question, str) or not question.strip():
        raise RequeteInvalide("« question » manquante")
    sources = corps.get("sources", SOURCES_PAR_DEFAUT)
    if not isinstance(sources, list) or not sources or not all(
            isinstance(s, str) and re.fullmatch(r"[a-z0-9_-]{1,40}", s) for s in sources):
        raise RequeteInvalide("« sources » doit être une liste de noms simples, ex. [\"demo\"]")
    reponse_eleve = corps.get("reponse_eleve")
    if reponse_eleve is not None and (not isinstance(reponse_eleve, str) or not reponse_eleve.strip()):
        raise RequeteInvalide("« reponse_eleve » doit être un texte non vide")
    for nom, texte in (("question", question), ("reponse_eleve", reponse_eleve or "")):
        if len(texte) > LONGUEUR_MAX:
            raise RequeteInvalide(f"« {nom} » dépasse {LONGUEUR_MAX} caractères")
    return question.strip(), sources, reponse_eleve, corps.get("flux", True) is not False


def chercher_extraits(question, sources):
    passages = []
    for source in sources:
        passages += index_de(source).extraits(question)
    return passages


def resume(p):
    return {"source": p["source"], "fichier": nom_affiche(p["fichier"]), "chemin": p["fichier"],
            "page": p["page"], "rubrique": p.get("rubrique") or ""}


def ligne(evenement):
    return json.dumps(evenement, ensure_ascii=False) + "\n"


def evenements(question, passages, reponse_eleve):
    """Générateur NDJSON : extraits, morceaux de texte au fil de l'eau, puis bilan."""
    yield ligne({"type": "extraits", "extraits": [resume(p) for p in passages]})
    morceaux, resultat = queue.Queue(), {}

    def generer():
        try:
            with _verrou_modele:
                resultat.update(repondre(LLM_PAR_DEFAUT, question, passages, afficher=morceaux.put,
                                         reponse_eleve=reponse_eleve))
        except Exception as e:  # Ollama arrêté, modèle absent…
            resultat["erreur"] = f"{type(e).__name__} : {e}"
        finally:
            morceaux.put(None)

    threading.Thread(target=generer, daemon=True).start()
    while (morceau := morceaux.get()) is not None:
        yield ligne({"type": "texte", "texte": morceau})
    if "erreur" in resultat:
        yield ligne({"type": "erreur", "message": resultat["erreur"]})
    else:
        yield ligne({"type": "fin", "reponse": resultat["reponse"], "citations_reparees": resultat["reparations"],
                     "mesures": {k: resultat[k] for k in MESURES}})


def repondre_d_un_bloc(question, passages, reponse_eleve):
    with _verrou_modele:
        r = repondre(LLM_PAR_DEFAUT, question, passages, reponse_eleve=reponse_eleve)
    return {"reponse": r["reponse"], "extraits": [resume(p) for p in passages],
            "citations_reparees": r["reparations"], "mesures": {k: r[k] for k in MESURES}}


async def route_question(requete):
    try:
        question, sources, reponse_eleve, flux = lire_demande(await requete.json())
        passages = await run_in_threadpool(chercher_extraits, question, sources)
    except json.JSONDecodeError:
        return JSONResponse({"erreur": "corps JSON illisible"}, status_code=400)
    except RequeteInvalide as e:
        return JSONResponse({"erreur": str(e)}, status_code=400)
    if flux:
        return StreamingResponse(evenements(question, passages, reponse_eleve),
                                 media_type="application/x-ndjson; charset=utf-8")
    try:
        return JSONResponse(await run_in_threadpool(repondre_d_un_bloc, question, passages, reponse_eleve))
    except Exception as e:
        return JSONResponse({"erreur": f"{type(e).__name__} : {e}"}, status_code=503)


def route_sante(requete):
    try:
        ollama = "version" in appeler_get("/api/version")
    except Exception:
        ollama = False
    sources = sorted(p.name.split("__")[0] for p in DOSSIER_INDEX.glob(nom_index("*", EMBEDDING_PAR_DEFAUT)))
    return JSONResponse({"ok": ollama, "ollama": ollama, "modele": LLM_PAR_DEFAUT,
                         "embedding": EMBEDDING_PAR_DEFAUT, "sources": sources})


def route_banque(requete):
    """Questions validées (skill questions-cours) des mêmes cours que l'IA : l'appli remplace toute sa banque par
    cette liste. Une question corrigée garde son id, une question rejetée n'y est plus."""
    sources = requete.query_params.getlist("source") or SOURCES_PAR_DEFAUT
    if not all(re.fullmatch(r"[a-z0-9_-]{1,40}", s) for s in sources):
        return JSONResponse({"erreur": "« source » doit être un nom simple, ex. demo"}, status_code=400)
    cours = banque_pour_appli(sources)
    return JSONResponse({"format": FORMAT_BANQUE, "sources": sources,
                         "nb_questions": sum(len(c["questions"]) for c in cours), "cours": cours},
                        headers={"Cache-Control": "no-store"})


PAGE_TEST = (Path(__file__).parent / "page_service.html").read_text(encoding="utf-8")


def route_accueil(requete):
    return HTMLResponse(PAGE_TEST)


app = Starlette(routes=[Route("/", route_accueil), Route("/sante", route_sante), Route("/banque", route_banque),
                        Route("/question", route_question, methods=["POST"])])

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Service RAG (127.0.0.1:8000)")
    parser.add_argument("--journal", help="écrire les messages dans ce fichier (lancement sans fenêtre)")
    args = parser.parse_args()
    if args.journal:
        Path(args.journal).parent.mkdir(parents=True, exist_ok=True)
        sys.stdout = sys.stderr = open(args.journal, "a", encoding="utf-8", buffering=1)
    journalisation = copy.deepcopy(LOGGING_CONFIG)
    for format_ in journalisation["formatters"].values():
        format_["fmt"] = "%(asctime)s " + format_["fmt"]
    uvicorn.run(app, host=HOTE, port=PORT, log_level="info", log_config=journalisation)
