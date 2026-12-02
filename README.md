# Révision Part-66 B2

Un assistant pour réviser la licence EASA Part-66 B2 (technicien avionique). Je lui pose des questions sur mes cours en
PDF, depuis le PC ou le téléphone, et il répond en citant le fichier et la page. Tout tourne sur mon portable, avec
[Ollama](https://ollama.com) : mes cours n'ont pas à partir en ligne.

Le dépôt contient :

- le service de questions-réponses sur les cours, avec un mode qui corrige une réponse rédigée ;
- un agent en ligne de commande, qui peut chercher plusieurs fois et convertir des nombres entre bases ;
- un générateur de questions de révision à partir des pages d'un cours ;
- l'application Android (`appli/`).

## Installation

Python 3.14, Ollama et une carte graphique. Je l'utilise sur un Ryzen 7 8845HS avec une RTX 4070 Laptop (8 Go) et
32 Go de RAM.

```powershell
pip install -r requirements.txt
```

```powershell
ollama pull bge-m3
```

```powershell
ollama pull gemma4:26b-a4b-it-q4_K_M
```

## Essayer

Mes cours ne sont pas dans le dépôt. `cours/demo/` contient un petit cours inventé, sur un bus de données qui n'existe
pas (le DEMOBUS) : si la réponse est juste, elle vient forcément du document.

```powershell
$env:PYTHONIOENCODING='utf-8'
```

```powershell
python scripts/indexer.py demo
```

Une question simple :

```powershell
python scripts/interroger.py "Comment est composé un mot DEMOBUS ?"
```

La même chose avec l'agent :

```powershell
python scripts/agent_rag.py "Quel est le débit du DEMOBUS, et combien vaut 11010110 en hexadécimal ?"
```

Le service et sa page de test, sur `http://127.0.0.1:8000` :

```powershell
python scripts/service_rag.py
```

Pour utiliser ses propres cours : mettre les PDF dans `cours/<nom>/`, lancer `indexer.py <nom>`, puis passer
`--source <nom>` ou modifier `SOURCES_PAR_DEFAUT` dans `service_rag.py`.

## Comment ça marche

```mermaid
flowchart LR
    P["PDF de cours"] -- "indexer.py" --> R["Index<br/>bge-m3 + SQLite"]
    A["Appli Android"] -- "Tailscale" --> S["service_rag.py"]
    C["agent_rag.py"] --> R
    S --> R
    S --> L["Gemma 4 26B<br/>(Ollama)"]
    C --> L
```

Le service fait une recherche puis rédige, et la réponse s'affiche au fur et à mesure. L'agent laisse le modèle choisir
entre chercher dans les cours, convertir un nombre ou répondre. Il n'est pas encore relié à l'application.

Quelques règles de l'agent sont imposées par le code, parce que le modèle seul se trompait :

- il ne répond pas sans avoir fait au moins une recherche, qui reprend la question telle quelle ;
- les conversions de base sont calculées par le code ;
- si sa réponse dit qu'une information manque, il doit lancer une recherche ciblée ;
- il s'arrête après 6 appels au modèle ou 3 recherches.

## Questions de révision

`generer_questions.py` rédige des QCM (et des questions à développer pour le module 7) à partir d'un cours :

```powershell
python scripts/generer_questions.py "demonstration" 1-3 --module M5
```

Chaque question est accompagnée d'une phrase de la page, dont la présence est vérifiée. Un second appel au modèle répond
au QCM sans connaître la solution prévue : s'il n'arrive pas à la même, la question est écartée. Il reste à relire et
valider à la main avec `banque_questions.py` ; seules les questions validées arrivent dans l'application.

## Application Android

Kotlin et Jetpack Compose, Android 8.0 minimum. Hors ligne : QCM avec répétition espacée, examens blancs, questions à
développer, statistiques, rappel quotidien et widget. Connectée au PC : poser une question aux cours, faire corriger une
réponse, récupérer les nouvelles questions.

Les questions incluses dans le dépôt (`assets/banque/exemples_fictifs.json`) sont inventées.

Pour compiler (JDK 21, SDK Android avec la plateforme 37), depuis `appli/` :

```powershell
.\gradlew.bat assembleDebug
```

Pour relier le téléphone, installer Tailscale sur les deux appareils, lancer sur le PC :

```powershell
tailscale serve --bg --https=443 127.0.0.1:8000
```

puis saisir `https://<nom-du-pc>.<reseau>.ts.net` dans Paramètres → IA de révision.

Le service n'écoute que sur `127.0.0.1` et ne demande pas de mot de passe : l'accès est réservé aux appareils du réseau
Tailscale. Ne pas l'exposer autrement (ni ouverture de port, ni `tailscale funnel`).

## Performances et choix du modèle

Mesures faites sur mes propres cours (171 PDF, 4345 passages, indexés en 96 s), donc non reproductibles avec le cours de
démonstration. Pour 16 questions sur 16, la bonne page était dans les 8 extraits retenus, et en tête pour 12.

| Sur 10 questions (médianes) | Qwen3.5 9B | Ministral 3 8B | Gemma 4 26B A4B |
|---|---|---|---|
| Premier mot | 1,4 s | 1,3 s | 5,2 s |
| Tokens par seconde | 32,0 | 25,7 | 28,9 |
| Part sur le GPU | 85 % | 84 % | 28 % |
| RAM au pic | 3,6 Go | 5,4 Go | 19,0 Go |

J'ai gardé Gemma pour la qualité de ses réponses, même s'il déborde largement des 8 Go de la carte. Avec l'agent, compter
16 à 75 secondes par réponse.

## Limites

- Les schémas et les pages scannées ne sont pas lus.
- Le modèle abîme parfois un nom de fichier dans une citation, ou écrit des formules en LaTeX.
- Le générateur écarte parfois de bonnes questions, et certaines explications sont maladroites.
- Pas encore de tests de l'application ni de version signée ; côté Python, seul le convertisseur est testé
  (`python tests/test_convertisseur.py`).
- Ce n'est pas une référence : toujours vérifier la page citée.

---

Code écrit avec l'aide de Claude Code. Police Inter Tight sous licence SIL Open Font License 1.1
(`appli/OFL.txt`).
