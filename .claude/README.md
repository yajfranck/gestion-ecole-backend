# Configuration Claude Code du backend

Cette configuration est propre au backend Java de gestion scolaire. Elle s'appuie sur `README.md`, `AGENTS.md`, les contrats API et les modules réellement présents. Elle ne configure pas les clients Angular ou Flutter.

## Organisation

```text
CLAUDE.md                         # Point d'entrée et import de AGENTS.md
.claude/
├── settings.json                 # Hooks partagés avec le projet
├── settings.local.json           # Préférences personnelles, ignorées par Git
├── rules/                        # Instructions chargées selon les fichiers
│   ├── backend-architecture.md
│   ├── api-contracts.md
│   ├── security-tenancy.md
│   ├── persistence-migrations.md
│   └── testing.md
├── skills/                       # Procédures réutilisables et commandes /...
│   ├── backend-feature/SKILL.md
│   ├── security-review/SKILL.md
│   ├── database-migration/SKILL.md
│   ├── backend-tests/SKILL.md
│   └── api-contract/SKILL.md
├── agents/                       # Spécialisations pour la délégation
├── hooks/                        # Initialisation Java et rappels ciblés
├── scripts/                      # Lancement de Maven avec Java 21
└── tests/                        # Tests des automatismes locaux
```

Les règles `paths` s'appliquent aux chemins relatifs à la racine du dépôt. Les compétences sont autonomes : aucune copie ou installation globale de skills n'est nécessaire. Il n'y a pas de répertoire `commands` redondant : les compétences exposent déjà leurs commandes.

## Utilisation

Lancer Claude Code depuis la racine du dépôt. Au premier usage, examiner et accepter la confiance du projet si Claude la demande. Les fichiers de configuration sont chargés par Claude Code ; pour une session déjà ouverte, la redémarrer après modification des hooks. Aucun appel à un modèle n'est nécessaire pour exécuter les scripts locaux.

Exemples :

```text
/backend-feature Ajouter le filtre demandé à la liste des élèves
/security-review Examiner les accès aux ressources pédagogiques
/database-migration Préparer une évolution de la persistance des salles
/backend-tests StudentControllerTests
/api-contract Vérifier la documentation du GET des élèves
```

Les compétences peuvent aussi être choisies par Claude selon la demande. Les agents n'imposent pas un modèle particulier : ils héritent du modèle de la conversation.

| Sous-agent | Usage | Accès déclaré |
| --- | --- | --- |
| `backend-developer` | Implémentation d'un module délimité | Lecture, édition et commandes |
| `security-reviewer` | Permissions, tenants, licences, tuteurs | Lecture seule |
| `database-reviewer` | Flyway, PostgreSQL et JPA | Lecture seule |
| `test-engineer` | Tests et diagnostic | Lecture, édition et commandes |
| `api-documenter` | Documentation des contrats | Lecture et édition, sans commandes |

L'agent principal attribue des fichiers distincts aux agents qui écrivent. Les restrictions de périmètre des agents qui éditent sont des consignes, pas un confinement technique par chemin. Les permissions habituelles de Claude restent applicables ; aucune autorisation globale de commandes ni désactivation des contrôles n'est ajoutée.

## Hooks

### Démarrage de session

`SessionStart` exécute `hooks/session-start.sh`. Il cherche un JDK 21 dans JAVA_HOME, puis avec l'utilitaire macOS, puis dans le PATH. Il vérifie la version effective et, si `CLAUDE_ENV_FILE` est fourni par Claude, y ajoute JAVA_HOME et le PATH pour les prochaines commandes Bash. Il rappelle de lire le README mais ne prétend pas l'avoir lu à la place de l'agent.

Si Java 21 manque, la session peut toujours servir à lire ou documenter ; le script Maven refuse de lancer le projet avec un autre JDK. Aucun JDK ni dépendance n'est téléchargé par ce hook.

### Après une édition

`PostToolUse`, pour `Edit`, `Write` et `MultiEdit`, appelle `hooks/check-api-doc.sh`, puis `backend-context.py`. Selon le fichier édité, il rappelle de vérifier tests, contrat API, isolation ou migrations. Il examine le fichier de l'événement, sans attribuer à Claude les modifications déjà présentes dans Git.

Ces rappels ne certifient pas la documentation et ne bloquent pas la réponse. Ils ne lancent ni tests, ni formatage, ni modification automatique. Les éditions faites via Bash ou un outil externe ne sont pas interceptées : la revue du diff et les règles restent nécessaires.

L'ancien hook `Stop` personnel à base de prompt est remplacé par cette configuration partagée ; l'ancien script du même nom est réutilisé pour le nouveau rappel. Les autres préférences locales sont conservées. Python 3 est nécessaire pour le rappel après édition ; s'il est absent, un message demande une vérification manuelle. Aucun paquet Python tiers n'est requis.

## Maven et vérification

```sh
bash .claude/scripts/maven.sh -version
bash .claude/scripts/maven.sh -Plocal -Dtest=StudentControllerTests test
bash .claude/scripts/maven.sh -Plocal test
python3 -m unittest discover -s .claude/tests -v
```

Le script fonctionne aussi hors de Claude Code et transmet les arguments à Maven Wrapper sans les réinterpréter. Sous Linux/CI, fournir Java 21 via JAVA_HOME ou PATH. Il ne fixe pas de chemin personnel de JDK, Maven ou Mockito. Les tests Maven peuvent nécessiter l'accès au dépôt de dépendances ; `-o` n'est utile que si le cache est complet.

`settings.json`, règles, compétences, agents, hooks et scripts sont destinés à être versionnés. Les préférences locales, instructions personnelles et worktrees Claude sont ignorés par Git. Aucun secret ne doit être ajouté à ces fichiers.

## Références officielles

- [Mémoire et règles par chemin](https://code.claude.com/docs/en/memory)
- [Paramètres partagés et locaux](https://code.claude.com/docs/en/settings)
- [Compétences et commandes](https://code.claude.com/docs/en/skills)
- [Sous-agents](https://code.claude.com/docs/en/sub-agents)
- [Hooks et environnement de session](https://code.claude.com/docs/en/hooks)
