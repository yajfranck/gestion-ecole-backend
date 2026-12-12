# Backend — gestion des établissements scolaires

@AGENTS.md

## Point de départ

- Lire le README avant toute nouvelle tâche, puis afficher exactement `CONSULTATION README TERMINÉ`. Indiquer dans la réponse finale que la documentation du projet a été consultée.
- Le README décrit aussi la cible produit : vérifier le code avant de présenter une fonctionnalité comme implémentée. Consulter `doc-api.md`, `swagger.yaml` et `authorization-migration.md` selon la demande.
- Backend uniquement dans ce dépôt : Java 21, Spring Boot 4.1.x, Maven Wrapper, PostgreSQL et Flyway. Le profil `local` utilise H2 en mode PostgreSQL. Vérifier les versions effectives dans `pom.xml`.
- Répondre en français ; identifiants de code en anglais, commentaires utiles en français.

## Carte du code existant

Racine Java : `src/main/java/com/galactique/gestionecole`.

| Modules | Responsabilité |
| --- | --- |
| `establishments`, `employees`, `positions`, `security` | Établissements, personnel, postes, identité et habilitations |
| `schoolclasses`, `timetables`, `rollover` | Années scolaires, classes, matières, salles, emplois du temps et reprise d'année |
| `students`, `guardians`, `enrollments`, `attendance` | Élèves, tuteurs, inscriptions et présences |
| `tuition`, `licenses` | Frais et paiements scolaires ; droits d'utilisation du SaaS |
| `learning`, `reporting`, `shared` | Contenus pédagogiques, tableaux de bord et éléments communs |

`assessments` existe comme emplacement de module ; vérifier son état avant de supposer que les notes et bulletins sont implémentés.

Vérifier les répertoires réellement présents avant de créer un package. Architecture par domaine : `api/controller`, `api/dto`, `api/exception`, `application`, `domain`, `infrastructure/persistence`. Le module `security` place son API sous `infrastructure/api` : respecter cette convention existante.

## Invariants à préserver

- Permissions `can_<entity>_<action>` sur les méthodes REST sensibles avec `@PreAuthorize` ; aucun droit déduit du nom d'un rôle administrateur.
- Vérifier établissement, année scolaire, appartenance des ressources, lien tuteur/enfant et licence selon le cas. Le périmètre plateforme est explicite et ne remplace pas une permission.
- Les autorités JWT sont relues en base dans le contexte demandé. Ne pas réintroduire de droits périmés ni de dérogation administrateur aux licences.
- Séparer les paiements de scolarité des abonnements SaaS. Préserver l'historique et les transactions atomiques des inscriptions, paiements et reprises d'année.
- Ne pas exposer d'entités JPA, de secrets, de jetons ou de données personnelles dans les réponses techniques ou les logs.
- Examiner `git status` avant de modifier ; conserver le travail existant. Pas de dépendance, de refonte globale, de commit ou de push sans nécessité ou demande.

## Validation et outils locaux

Utiliser `bash .claude/scripts/maven.sh` à la place d'un Maven lancé avec le JDK par défaut. Ce script sélectionne et vérifie Java 21 sans télécharger de JDK.

```sh
bash .claude/scripts/maven.sh -version
bash .claude/scripts/maven.sh -Plocal -Dtest=StudentControllerTests test
bash .claude/scripts/maven.sh -Plocal test
bash .claude/scripts/maven.sh -Plocal spring-boot:run -Dspring-boot.run.profiles=local
```

Lancer les tests pertinents après une implémentation. Ne jamais désactiver ou supprimer un test pour faire passer une suite. Documenter honnêtement les vérifications exécutées et les blocages. Pour un endpoint modifié, tenir `doc-api.md` et le contrat `swagger.yaml` cohérents.

## Compétences et délégation

- `/backend-feature` : implémenter une évolution backend de bout en bout.
- `/security-review` : examiner permissions, périmètres, licences et accès aux données.
- `/database-migration` : faire évoluer le schéma et la persistance.
- `/backend-tests` : choisir, écrire et exécuter les tests appropriés.
- `/api-contract` : vérifier et documenter un contrat REST.

Sous-agents disponibles : `backend-developer`, `security-reviewer`, `database-reviewer`, `test-engineer`, `api-documenter`. Déléguer quand la tâche le justifie, avec un objectif et des fichiers précis. Une petite modification peut rester dans la conversation principale. Éviter les écritures concurrentes sur les mêmes fichiers ; les agents de revue restent en lecture seule. L'agent principal intègre les résultats et vérifie le résultat final.

Les règles ciblées sont dans `.claude/rules/`. Le fonctionnement des hooks et des commandes est décrit dans `.claude/README.md`.
- connexion ssh au serveur: ssh claude-admin@77.216.209.118