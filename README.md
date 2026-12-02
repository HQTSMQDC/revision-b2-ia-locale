# Agent de révision local pour la licence EASA Part-66 B2

Un assistant de révision pour technicien avionique qui tourne **entièrement sur un PC portable** : il répond à partir
de mes cours en PDF, cite le fichier et la page, corrige mes réponses rédigées, et je l'interroge depuis mon
téléphone Android. Aucune API en ligne pour répondre aux questions.

## Pourquoi en local

- **Droits et confidentialité** : des cours de formation ne sont pas forcément diffusables : ils ne partent pas en ligne pour être interrogés.
- **Coût** : pas d'abonnement ni de facturation à l'usage.
- **Contrôle** : le modèle, les réglages et les données restent sur ma machine.

## Architecture

```mermaid
flowchart LR
    A["Appli Android<br/>(appli/)"] -- "HTTPS via Tailscale" --> S["Service Starlette<br/>127.0.0.1:8000"]
    S --> R["Recherche<br/>bge-m3 + SQLite"]
    S --> L["Gemma 4 26B<br/>Ollama, 127.0.0.1"]
    P["PDF de cours"] -- "indexer.py" --> R
    C["Agent en ligne de commande<br/>agent_rag.py"] --> R
    C --> L
    C --> T["Convertisseur de bases"]
```

Deux chemins partagent le même index et le même modèle :

| | Service (`service_rag.py`) | Agent (`agent_rag.py`) |
|---|---|---|
| Utilisation | appli Android et page web de test | ligne de commande |
| Déroulement | une recherche, puis la réponse | boucle d'actions avec outils |
| Affichage | au fil de l'eau | d'un bloc, avec la trace des actions |
| Mode correction | oui | non |

L'agent n'est pas encore relié à l'application.

## La boucle de l'agent

Le modèle reçoit la question et deux outils : `chercher_dans_les_cours` et `convertir_base`. À chaque étape, il appelle
un outil ou répond. Le code ajoute des garde-fous, chacun né d'un défaut observé :

| Défaut observé | Garde-fou |
|---|---|
| Conversions binaire / hexadécimal fausses quand le modèle calcule de tête | conversion faite par du code (`convertir_base`) |
| Réponse donnée sans avoir ouvert le cours | recherche imposée avant toute réponse |
| La reformulation de la requête par le modèle perdait des pages | la question d'origine est toujours incluse dans la 1re recherche |
| Le modèle ne relançait jamais de recherche de lui-même | auto-contrôle : si la réponse avoue un manque, le code demande une recherche ciblée |

Limites de la boucle : 6 appels au modèle et 3 recherches au maximum. L'auto-contrôle repère des formules comme
« ne précise pas » : un oubli que la réponse ne signale pas lui échappe.

## Installation

Il faut Python 3.14 (version utilisée pour le développement), [Ollama](https://ollama.com) et une carte graphique
(testé sur 8 Go de VRAM, 32 Go de RAM).

```powershell
pip install -r requirements.txt
```

```powershell
ollama pull bge-m3
```

```powershell
ollama pull gemma4:26b-a4b-it-q4_K_M
```

## Essayer avec le cours de démonstration

Mes vrais cours ne sont pas publiés. Le dépôt contient un petit cours écrit pour l'occasion
(`cours/demo/`), avec un bus de données **fictif** : une réponse juste sur ce bus ne peut venir que du document.

```powershell
$env:PYTHONIOENCODING='utf-8'
```

```powershell
python scripts/indexer.py demo
```

```powershell
python scripts/agent_rag.py "Quel est le débit du DEMOBUS, et combien vaut 11010110 en hexadécimal ?"
```

```powershell
python scripts/interroger.py "Comment est composé un mot DEMOBUS ?"
```

```powershell
python scripts/service_rag.py
```

La dernière commande ouvre la page de test sur `http://127.0.0.1:8000`.

Test du convertisseur (sans modèle) :

```powershell
python tests/test_convertisseur.py
```

Pour vos propres cours : déposer les PDF dans `cours/<nom>/`, lancer `indexer.py <nom>`, puis passer
`--source <nom>` ou modifier `SOURCES_PAR_DEFAUT` dans `service_rag.py`.

## Mesures

Réalisées sur un portable avec Ryzen 7 8845HS, RTX 4070 Laptop 8 Go et 32 Go de RAM, sur un **corpus de test privé**
(171 PDF indexés, 4345 passages, indexés en 96 s). Elles ne sont donc pas reproductibles avec le cours de démonstration.

**Recherche** : la bonne page figure dans les 8 extraits pour 16 questions sur 16, en 1re position pour 12 sur 16.

**Choix du modèle** (10 questions, mêmes extraits, valeurs médianes, modèle déjà chargé) :

| | Qwen3.5 9B | Ministral 3 8B | Gemma 4 26B A4B |
|---|---|---|---|
| 1er mot | 1,4 s | 1,3 s | 5,2 s |
| Génération (tokens/s) | 32,0 | 25,7 | 28,9 |
| Part du modèle sur le GPU | 85 % | 84 % | 28 % |
| RAM au pic | 3,6 Go | 5,4 Go | 19,0 Go |

Gemma 4 a été retenu pour la qualité des réponses (pas d'invention relevée, les 4 erreurs d'une réponse piégée
repérées), malgré sa lenteur. Qwen3.5 9B reste le plan B.

**Agent** : essais sur quelques questions du même corpus, 16 à 75 s par réponse. La recherche ciblée de
l'auto-contrôle a retrouvé des pages manquées par la première recherche sur deux d'entre elles.

## Limites connues

- Les schémas et les pages scannées ne sont pas lus.
- Le modèle abîme parfois un nom de fichier dans une citation ; la réparation automatique n'attrape pas tous les cas.
- Des formules en LaTeX apparaissent parfois malgré la consigne.
- Ce n'est pas une source de référence : toujours vérifier la page citée.

## Ce qu'un matériel plus puissant permettrait

Gemma 4 26B ne tient pas dans 8 Go de VRAM : il tourne surtout sur le processeur et la RAM, et lit le contexte environ
quatre fois plus lentement que les modèles de 8 à 9 milliards de paramètres. Or l'agent relit le contexte à chaque
étape. Avec plus de VRAM : des réponses plus rapides, plus d'étapes possibles dans la boucle, et la lecture des
schémas par un modèle multimodal.

## Autres éléments

- **Qui peut interroger le service ?** Il n'écoute que sur `127.0.0.1` : rien n'est ouvert sur le Wi-Fi ni sur
  Internet. Le téléphone y accède par `tailscale serve`, un tunnel chiffré réservé aux appareils de mon réseau privé
  Tailscale. Le service ne demande pas de mot de passe : c'est ce réseau privé qui fait le contrôle d'accès. Il ne
  faut donc pas l'exposer autrement (ni ouverture de port, ni `tailscale funnel`).

## Questions de révision créées en local

`scripts/generer_questions.py` crée des QCM (et des questions à développer pour le module 7) avec le modèle local :

1. **Rédaction** : le modèle propose des questions, chacune avec une phrase recopiée de la page.
2. **Relecture à l'aveugle** : un second appel reçoit les 3 réponses sans savoir laquelle est prévue juste. La question
   n'est gardée que s'il désigne la même, et elle seule.
3. **Contrôles par le code** : la preuve doit figurer dans la page, les doublons sont refusés.
4. **Validation humaine** : seules les questions validées sont envoyées à l'appli (`GET /banque`).

```powershell
python scripts/generer_questions.py "demonstration" 1-3 --module M5
```

Sur 5 QCM volontairement construits pour le test (1 correct, 4 défectueux) et 1 question dépendant de la page, la
relecture a accepté le correct et rejeté les cinq autres. Environ 2 minutes pour 6 pages sur le portable. La relecture
écarte parfois de bonnes questions, et certaines explications restent maladroites : la validation humaine est nécessaire.
Les schémas ne sont pas lus.

## L'application Android (`appli/`)

Kotlin, Jetpack Compose et Material 3, Android 8.0 minimum. Elle sert à réviser hors ligne (QCM avec répétition
espacée, examens blancs, questions à développement du module 7, statistiques, rappel quotidien, widget) et interroge
l'IA du PC :

| Appel au service | Dans l'appli |
|---|---|
| `GET /sante` | « Tester la connexion » |
| `POST /question` | « Demander au cours » et « Faire corriger ma réponse », réponse au fil de l'eau, annulable |
| `GET /banque` | « Mettre à jour les questions » : copie gardée sur le téléphone, progression conservée |

La connexion à l'IA et la mise à jour de la banque ont été essayées sur un téléphone réel avec le corpus privé.
L'appli ne contient aucune vraie question : `assets/banque/exemples_fictifs.json` est inventé.

**Compiler** (JDK 21, SDK Android avec la plateforme 37), depuis le dossier `appli/` :

```powershell
.\gradlew.bat assembleDebug
```

**Relier le téléphone au PC** : installer Tailscale sur les deux, lancer sur le PC la commande ci-dessous, puis saisir
l'adresse `https://<nom-du-pc>.<reseau>.ts.net` dans Paramètres → IA de révision.

```powershell
tailscale serve --bg --https=443 127.0.0.1:8000
```

Il n'y a pas encore de tests automatiques ni de version « release » signée.

## Développement

Le code a été écrit avec l'aide d'un assistant de programmation (Claude Code) ; les besoins, les choix et les essais
sur matériel sont les miens.

La police Inter Tight (`appli/app/src/main/res/font/`) est distribuée sous licence SIL Open Font License 1.1.
