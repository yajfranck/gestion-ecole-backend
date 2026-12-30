# Plateforme de gestion des établissements scolaires privés

> **Document de cadrage fonctionnel et technique**  
> Version 1.0 — 14 octobre 2026  
> État : spécifications de référence; l'implémentation est en cours, voir le tableau ci-dessous.

### État d'implémentation

Ce document décrit la cible. Une fonctionnalité citée plus bas n'est donc pas forcément disponible.

| Domaine | État |
|---|---|
| Établissements, années, périodes, classes, salles, matières, emplois du temps, reprise d'année | Implémenté |
| Comptes, rôles, postes, personnel, tuteurs, portail parent | Implémenté |
| Compte parent en ligne, recherche d’école, dossier d’admission configurable et invitation immédiate ou après paiement du premier frais requis | Implémenté |
| Élèves, statuts de dossier et historique, inscriptions, import CSV, certificats | Implémenté |
| Présences journalières (présent, absent, en retard) | Implémenté |
| Frais, échéanciers, encaissements, reçus, rapports | Implémenté |
| Cours, devoirs, pièces jointes et séances à distance par lien externe | Implémenté ; visioconférence intégrée hors MVP |
| Offres, licences, abonnements SaaS, factures et paiements manuels, quotas | Implémenté ; aucun prélèvement ni paiement en ligne |
| Campus (fonctionnalité `MULTI_CAMPUS`), annonces et messagerie dans l'application, journal d'audit général | Implémenté |
| Notes, bulletins, examens officiels (CEP, BEPC, Probatoire, Bac, GCE) | Implémenté |
| Justification d'absence, clôture de caisse, QR code de vérification des documents | Implémenté |
| SMS (Orange) et connexion des parents par SMS | Implémenté ; inactif sans compte Orange SMS |
| Paiement des frais par Orange Money et MTN MoMo (Notch Pay, un compte par école) | Implémenté ; inactif sans `ONLINE_PAYMENT_ENCRYPTION_KEY` et la clé de l'école |
| Appel et saisie des notes hors ligne (web et mobile) | Implémenté ; la page ou la salle doit avoir été ouverte avant la coupure |
| Interface en anglais (web et mobile) | Implémenté ; PDF, SMS et messages du serveur en français |

## 1. Vision du produit

Construire une plateforme web et mobile permettant aux établissements scolaires privés de gérer leurs activités administratives et pédagogiques, de communiquer avec les familles et de proposer des cours à distance.

La solution est conçue comme un **SaaS multi-établissements**. Chaque école dispose de son espace, de ses utilisateurs, de ses élèves, de ses réglages et de ses données. L’éditeur de la plateforme gère les offres commerciales et les paramètres de référence.

### Objectifs

- Centraliser les informations de l’école, des élèves, des familles et du personnel.
- Simplifier les inscriptions, le suivi des présences et les paiements scolaires.
- Donner aux parents un accès mobile aux informations et services auxquels ils ont souscrit.
- Permettre l’organisation de cours à distance.
- Adapter la solution aux différents pays : programmes, règles de notation, devises et moyens de paiement.
- Fournir aux directions une vue claire sur les effectifs, les impayés et l’activité scolaire.

### Public cible

- Écoles maternelles, primaires et secondaires privées.
- Directions, administrateurs, secrétariats, comptables et enseignants.
- Parents ou tuteurs légaux et élèves, selon leur âge et les règles de l’établissement.
- Super administrateurs de la plateforme.

## 2. Principes de fonctionnement

### 2.1 Multi-établissements

Chaque établissement est un tenant logique. Les données métier doivent toujours être rattachées à un établissement et les accès doivent être contrôlés côté serveur. Un utilisateur peut être membre de plusieurs établissements avec des rôles différents.

Un établissement peut éventuellement gérer plusieurs sites ou campus. Cette option peut être activée selon l’offre souscrite.

### 2.2 Paramètres configurables

Le super administrateur définit les paramètres de référence et les valeurs disponibles. L’administrateur d’école choisit et ajuste les paramètres autorisés pour son établissement.

| Paramètre | Référence plateforme | Réglage établissement |
|---|---|---|
| Pays et programmes scolaires | Catalogue de programmes | Programme applicable |
| Notation | Barèmes et règles de calcul disponibles | Barème, coefficients et règles autorisés |
| Devise | Devises prises en charge | Devise de facturation de l’école |
| Paiements | Fournisseurs et méthodes disponibles | Méthodes acceptées par l’école |
| Année et calendrier | Modèles éventuellement proposés | Années, périodes, dates et jours fériés |
| Frais scolaires | Aucune grille imposée | Frais, échéances, remises et pénalités |
| Modules et capacités | Catalogue de fonctionnalités | Modules actifs selon le forfait |

Les paramètres sont versionnés lorsque leur modification pourrait changer le calcul ou l’interprétation de données historiques. Les notes et paiements déjà enregistrés doivent conserver leur contexte d’origine.

### 2.3 Deux types de paiement à séparer

1. **Abonnement logiciel** : paiement de l’école à l’éditeur de la plateforme pour l’utilisation du SaaS.
2. **Frais scolaires** : paiement du parent à l’école pour la scolarité, l’inscription, le transport ou d’autres services de l’établissement.

Ces flux ont des factures, des reçus, des comptes de suivi et des rapprochements distincts. Un paiement scolaire ne règle pas l’abonnement logiciel, et inversement.

## 3. Rôles et droits

Les permissions sont attribuées par rôle et limitées au périmètre de l’établissement concerné.

Les autorisations fonctionnelles REST sont déclarées sur les méthodes des contrôleurs avec `@PreAuthorize` et des permissions `can_<entity>_<action>`. Le rôle plateforme `ADMIN` reçoit explicitement `can_establishment_onboard` pour créer des établissements et inviter leur premier administrateur ; ce droit n’est pas déduit de son nom. Les autres rôles administrateurs n’accordent aucun accès automatique, y compris aux licences. Les autorités JWT sont relues en base et limitées au contexte d’établissement ; une révocation s’applique dès la requête suivante. Le périmètre plateforme est attribué explicitement via `security_role_scopes` et reste indépendant des permissions. Tous les comptes restent soumis aux licences, aux liens de propriété, à l’isolation des établissements et aux règles métier. Les catalogues de permissions restent complets ; seules les permissions autorisées sont délégables dans un rôle local.

Le super administrateur (`ADMIN`) peut inviter des **administrateurs techniques** (nom, prénoms, e-mail). La personne reçoit un lien valable 48 heures pour choisir son mot de passe. Le rôle `PLATFORM_TECHNICAL_ADMIN` a les permissions de `ADMIN`, sauf `can_technical_admin_create` et `can_technical_admin_update` : seul le super administrateur invite, désactive ou réactive un administrateur technique. Ces deux permissions ne peuvent être ni ajoutées ni retirées par la gestion des rôles. Modifier `ADMIN` depuis l’application met aussitôt `PLATFORM_TECHNICAL_ADMIN` à jour.

## Configuration SMTP Gmail

Les invitations du personnel et des tuteurs utilisent le fournisseur SMTP configuré par l’environnement. Pour Gmail, renseigner `smtp.gmail.com`, le port `587`, STARTTLS et l’adresse Gmail complète dans `SMTP_USERNAME`. Le fichier Compose transmet ces variables au backend ; son hôte SMTP par défaut est Gmail. Pour un lancement hors Compose, fournir également ces variables afin de remplacer les valeurs historiques Yahoo de `application.yaml`.

Activer la validation en deux étapes du compte Google puis générer un [mot de passe d’application](https://support.google.com/accounts/answer/185833?hl=fr). Fournir ce secret dans `SMTP_PASSWORD`. Aucun mot de passe ne doit être stocké dans le dépôt.

Avant de lancer l’application, définir la configuration dans le shell, ou renseigner les mêmes variables dans le `.env` du serveur pour Docker Compose :

```sh
export SMTP_HOST='smtp.gmail.com'
export SMTP_PORT='587'
export SMTP_USERNAME='<adresse-gmail-complete>'
export SMTP_PASSWORD='<mot-de-passe-application-google>'
export SMTP_AUTH='true'
export SMTP_STARTTLS='true'
```

Les paramètres `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_AUTH`, `SMTP_STARTTLS`, `EMPLOYEE_INVITATION_FROM` et `GUARDIAN_INVITATION_FROM` peuvent être surchargés par l’environnement de l’application. Les expéditeurs du personnel et des tuteurs utilisent `SMTP_USERNAME` par défaut. Ne pas inscrire de mot de passe dans les fichiers versionnés.

Le reverse proxy placé devant l’API doit transmettre `X-Forwarded-For` : les limites de connexion, d’inscription et de mot de passe oublié s’appliquent par adresse IP. Sans cet en-tête, seuls les plafonds par identifiant et par compte s’appliquent.

Les invitations du personnel et des tuteurs ainsi que les certificats de scolarité partent toujours par ce serveur SMTP, dans tous les environnements : sans identifiants valides, l’envoi échoue et l’API le signale. Pour essayer l’application sans écrire à de vraies adresses, viser un serveur SMTP de test local (`SMTP_HOST=localhost`, `SMTP_AUTH=false`, `SMTP_STARTTLS=false`).

L’hôte et le port des liens d’invitation du personnel (y compris le premier administrateur d’école) et des tuteurs sont configurables dans `src/main/resources/application.yaml` :

```yaml
app:
  invitations:
    scheme: ${INVITATION_SCHEME:http}
    host: ${INVITATION_HOST:localhost}
    port: ${INVITATION_PORT:4200}
```

`host` contient uniquement le nom de domaine ou l’adresse, sans protocole, port ni chemin. Par exemple, `scheme: https`, `host: ecole.example.org`, `port: 443` produisent `https://ecole.example.org:443/accept-invitation` pour le personnel `/accept-guardian-invitation` pour les tuteurs et `/accept-admin-invitation` pour les administrateurs techniques (`TECHNICAL_ADMIN_INVITATION_ACCEPT_URL`), avec le token dans le fragment `#token=...`. Ces liens pointent vers le client web ; le port est celui du client web, indépendant de celui de l’API et du serveur SMTP. Les variables `EMPLOYEE_INVITATION_ACCEPT_URL` (ou l’ancienne `STAFF_INVITATION_ACCEPT_URL`) et `GUARDIAN_INVITATION_ACCEPT_URL` restent prioritaires pour remplacer une URL complète, notamment son chemin.

Le journal d’audit est conservé 1 an par défaut, puis purgé définitivement. La durée et le fuseau d’affichage se règlent au même endroit :

```yaml
app:
  audit:
    retention: ${AUDIT_RETENTION:P1Y}
    purge-interval: ${AUDIT_PURGE_INTERVAL:PT24H}
    time-zone: ${AUDIT_TIME_ZONE:Africa/Douala}
```

| Rôle | Principales responsabilités |
|---|---|
| Administrateur plateforme (`ADMIN`) | Administrer les établissements, la sécurité, les licences et le dashboard plateforme selon les permissions explicitement attribuées |
| Administrateur d’école | Configurer l’école, gérer les rôles et permissions locaux, les années, classes, utilisateurs, modules et paramètres |
| Direction | Consulter les tableaux de bord et rapports, superviser les opérations |
| Secrétariat | Gérer les dossiers, inscriptions, classes et communications administratives |
| Comptable / caissier | Gérer les frais scolaires, encaissements, reçus, échéanciers et impayés |
| Enseignant | Consulter ses classes, gérer les présences et, selon les modules activés, les cours et évaluations |
| Parent / tuteur | Consulter les informations de ses enfants et utiliser les services activés |
| Élève | Accéder aux contenus ou cours autorisés, si l’établissement active cet accès |

Le modèle doit permettre de préciser les droits fins sans multiplier inutilement les rôles prédéfinis. Les actions sensibles (remboursement, changement de droits, clôture d’année, modification d’un paiement) doivent être journalisées.

## Configuration PostgreSQL (profil `production`)

Le profil `production` (`src/main/resources/application-production.yaml`) cible le service `postgres` du `docker-compose.yml` de déploiement (image `postgres:17-alpine`). Ce service n'expose aucun port sur l'hôte : il n'est joignable que depuis le réseau Compose, sous le nom d'hôte `postgres` et le port `5432`. Un backend lancé hors de ce `docker-compose` doit donc rejoindre le même réseau.

Les variables reprennent volontairement les noms du service `postgres`, pour qu'un seul fichier `.env` alimente la base et le backend :

| Variable | Obligatoire | Défaut | Usage |
|---|---|---|---|
| `POSTGRES_DB` | oui | — | Nom de la base |
| `POSTGRES_USER` | oui | — | Utilisateur applicatif |
| `POSTGRES_PASSWORD` | oui | — | Mot de passe ; jamais dans un fichier versionné |
| `POSTGRES_HOST` | non | `postgres` | Nom du service Compose |
| `POSTGRES_PORT` | non | `5432` | Port PostgreSQL |
| `DB_POOL_MAX_SIZE` | non | `10` | Taille maximale du pool HikariCP |
| `DB_POOL_MIN_IDLE` | non | `2` | Connexions inactives conservées |
| `DB_CONNECTION_TIMEOUT_MS` | non | `30000` | Délai d'obtention d'une connexion |

Les autres variables requises au démarrage restent `JWT_SECRET`, `SMTP_PASSWORD` et `INVITATION_SCHEME` / `INVITATION_HOST` / `INVITATION_PORT`.

L'image Docker active ce profil par défaut (`ENV SPRING_PROFILES_ACTIVE=production`). Pour un essai en H2 dans le conteneur : `-e SPRING_PROFILES_ACTIVE=local`.

Règles appliquées par ce profil :

- Flyway est seul responsable du schéma, sur `classpath:db/migration` uniquement. `db/migration-local`, qui amorce le compte de développement `admin-tech`, ne s'exécute jamais ici.
- `spring.jpa.hibernate.ddl-auto` vaut `validate` : les entités sont comparées au schéma migré au démarrage, sans jamais modifier la base.
- `baseline-on-migrate` reste désactivé. Conformément à la baseline décrite plus bas, une base ayant exécuté les anciennes migrations n'est pas reprise : utiliser une base neuve, sans contourner les contrôles Flyway.
- La console H2 est explicitement désactivée. Le starter `spring-boot-h2console` étant en portée `compile`, `h2-2.5.250.jar` est présent dans le JAR livré même sans le profil Maven `local`.
- L'indicateur de santé `mail` est désactivé (`management.health.mail.enabled: false`). Le `HEALTHCHECK` de l'image interroge `/actuator/health`, seule route actuator publique ; `MailHealthIndicator` y ouvrirait une connexion SMTP, si bien qu'une panne du fournisseur ou un identifiant invalide rendrait le conteneur `unhealthy` et ferait annuler par `deploy-backend.sh` un déploiement par ailleurs sain. La vivacité du conteneur ne dépend donc que de la base, du disque et du processus ; les échecs d'envoi restent visibles dans les journaux.

### Premier compte administrateur en production

Les migrations de production ne créent **aucun** compte : le seul amorçage du projet est `db/migration-local/V2__seed_local_admin_account.sql`, qui crée `admin-tech` et ne s'exécute jamais hors du profil `local` — `ProductionFlywayTests.productionMigrationsDoNotCreateDefaultAdminAccount` le vérifie. Sur une base neuve, `security_user_accounts` est donc vide et toute connexion répond `401`, avec dans les journaux :

```
WARN ... AuthenticationController : Login rejected (BadCredentialsException)
```

Ce message ne distingue pas les deux causes possibles : Spring Security convertit `UsernameNotFoundException` en `BadCredentialsException` (`hideUserNotFoundExceptions`, actif par défaut), si bien qu'un compte absent et un mot de passe faux produisent la même ligne. Un compte désactivé ou verrouillé, lui, donnerait `DisabledException` ou `LockedException`.

`scripts/bootstrap-admin.sh` traite les deux cas, sur le serveur :

```sh
sudo bash /opt/gestion-ecole/bin/bootstrap-admin.sh admin           # créer le compte
sudo bash /opt/gestion-ecole/bin/bootstrap-admin.sh --reset admin   # changer son mot de passe
```

- Le mot de passe est saisi de façon masquée : il ne passe ni par `argv`, ni par l'historique du shell, ni par les journaux. Mêmes bornes que l'application : 12 à 72 octets, 72 étant la limite de bcrypt.
- Le hash est produit par `python3 bcrypt` (préfixe `$2b$`, accepté par `BCryptPasswordEncoder`) et transmis à `psql` comme variable citée, jamais interpolé dans le SQL.
- Le rôle `ADMIN` existe déjà en production — `V1`, `V18` et `V19` l'amorcent avec le périmètre `PLATFORM` et ses permissions ; le script ne fait que rattacher le compte. Aucune ligne `employees` n'est requise.
- La création refuse un compte existant, `--reset` refuse un compte absent : aucun des deux modes ne peut agir par erreur. `--reset` supprime aussi les `security_refresh_tokens` du compte, sans quoi une session ouverte avec l'ancien mot de passe continuerait à se renouveler.

Ce travail reste volontairement hors des migrations Flyway : un hash de mot de passe est un secret et n'a pas sa place dans un fichier versionné.

### Service `backend` du `docker-compose.yml`

Le `docker-compose.yml` à la racine reprend les services `jenkins`, `jenkins-agent`, `nginx` et `postgres` du serveur, et ajoute le service `backend`. Points à connaître :

- Le pipeline Jenkins ne démarre aucun conteneur : il dépose une archive d'image dans `/opt/gestion-ecole/images/backend`. Il faut charger l'image et fixer son tag avant de démarrer le service.
- `depends_on: postgres: condition: service_healthy` : Flyway migre le schéma au démarrage, la base doit répondre avant.
- `LEARNING_STORAGE_ROOT` est fixé à `/var/lib/gestion-ecole/learning-private`, le répertoire préparé par le Dockerfile pour l'uid `10001`, avec un volume nommé `backend_learning_data`. Sans cette variable, le défaut applicatif place les pièces jointes pédagogiques dans le `/tmp` du conteneur, où elles sont perdues à chaque remplacement.
- L'API n'est publiée que sur `127.0.0.1:8080` par défaut. Pour l'exposer, ajouter une règle vers `backend:8080` dans `nginx.conf` plutôt que d'ouvrir ce port.

Mise en service ou mise à jour :

```sh
gunzip -c /opt/gestion-ecole/images/backend/gestion-ecole-api-<sha>-<build>.tar.gz | docker load
# renseigner BACKEND_IMAGE_TAG=<sha>-<build> dans .env
docker compose up -d backend
```

### Configuration externe du backend

La configuration livrée dans l'image (`application.yaml`, `application-production.yaml`) peut être complétée depuis le serveur, sans reconstruire l'image. Le dossier `backend-config/`, placé à côté du `docker-compose.yml`, est monté en lecture seule dans `/app/config`, que Spring Boot lit au démarrage.

```sh
cd /opt/projects/school_maangeemnt
# déposer d'abord backend-config/application.yaml.example dans backend-config/
cp backend-config/application.yaml.example backend-config/application.yaml
chmod 755 backend-config && chmod 644 backend-config/application.yaml
docker compose up -d backend        # première fois : crée le montage
docker compose restart backend      # après chaque modification du fichier
```

- Une clé du fichier externe remplace celle de l'image ; une clé absente garde sa valeur d'origine.
- `application.properties` est accepté aussi. Si les deux formats définissent la même clé, `.properties` l'emporte : n'en utiliser qu'un.
- Les secrets (`POSTGRES_PASSWORD`, `JWT_SECRET`, `SMTP_PASSWORD`) restent dans le `.env`. Le fichier doit être lisible par l'uid `10001` du conteneur.
- Une valeur écrite en dur ignore la variable du `.env` ; une expression `${VARIABLE:défaut}` continue de la lire.
- Un fichier invalide empêche le démarrage : consulter `docker compose logs --tail 50 backend`, puis corriger ou renommer le fichier.
- `BACKEND_CONFIG_DIR`, dans le `.env`, permet de choisir un autre dossier.

### Déploiement automatique sur le serveur

`scripts/deploy-backend.sh` ferme la boucle laissée ouverte par le pipeline : il choisit l'archive la plus récente, charge l'image, bascule `BACKEND_IMAGE_TAG` dans le `.env`, redémarre le service et attend l'état sain. En cas d'échec, il revient au tag précédent et sort en code non nul.

```sh
install -D -m 750 scripts/deploy-backend.sh /opt/gestion-ecole/bin/deploy-backend.sh
install -D -m 644 scripts/systemd/gestion-ecole-deploy.service /etc/systemd/system/
install -D -m 644 scripts/systemd/gestion-ecole-deploy.path    /etc/systemd/system/
install -D -m 644 scripts/systemd/gestion-ecole-deploy.timer   /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now gestion-ecole-deploy.path gestion-ecole-deploy.timer
```

L'unité `.path` déclenche le déploiement dès qu'une archive apparaît ; le `.timer` rattrape toutes les 15 minutes un événement perdu. Journal : `journalctl -u gestion-ecole-deploy -f`.

Vérifier avant d'activer : `deploy-backend.sh --dry-run`. Autres options : `--force` (redéployer le même tag), `--archive CHEMIN` (revenir à une version précise), `--help`.

Réglages par variables d'environnement : `COMPOSE_PROJECT_DIR` (défaut `/opt/projects/school_maangeemnt`), `ARCHIVE_DIR`, `IMAGE_NAME`, `SERVICE_NAME`, `KEEP_IMAGES` (défaut `2`), `KEEP_ARCHIVES` (défaut `1`), `HEALTH_TIMEOUT` (défaut `240` s), `LOCK_FILE`.

Le script exige `flock` (paquet `util-linux`) et refuse de démarrer sans, plutôt que de laisser croire qu'un déploiement concurrent est en cours.

**Rétention des images sur l'hôte.** Le script ne garde que les `KEEP_IMAGES` images les plus récentes, soit par défaut l'image en service et la précédente : de quoi revenir en arrière, et rien de plus (~180 Mo par image backend). L'image en service et celle qui l'était avant le déploiement ne sont jamais candidates, quelle que soit la valeur de `KEEP_IMAGES`. La purge tourne aussi lorsqu'il n'y a rien à déployer — déclenchement du `.timer`, retour arrière manuel, abaissement de `KEEP_IMAGES` — pour que la limite tienne sans attendre le build suivant. `deploy-frontend.sh` applique la même valeur à `gestion-ecole-front`.

**Rétention des archives sur l'hôte.** Le script ne garde que les `KEEP_ARCHIVES` archives les plus récentes de `ARCHIVE_DIR`, soit par défaut le seul dernier dépôt du pipeline. L'archive retenue pour le déploiement en cours n'est jamais supprimée, y compris passée en `--archive` ; les transferts `.part` et les fichiers étrangers au motif `<IMAGE_NAME>-*.tar.gz` sont hors de portée. Comme pour les images, la purge tourne aussi quand il n'y a rien à déployer, et `deploy-frontend.sh` applique la même valeur. Le pipeline backend purge de son côté avec la même limite (`KEEP_ARCHIVES`, 1 dans le `Jenkinsfile`), ce qui libère l'espace dès la publication, sans attendre le déploiement.

**Conséquence sur le retour arrière.** Une seule archive subsistant sur l'hôte, `--archive CHEMIN` ne permet plus de remonter au-delà de l'image précédente : le retour arrière repose désormais sur les `KEEP_IMAGES` images chargées. Pour revenir plus loin, il faut relancer le build correspondant dans Jenkins. Les archives déposées hors de `ARCHIVE_DIR` ne sont purgées par personne : elles sont à retirer à la main.

**Limite du retour arrière** : si le démarrage échoue *après* que Flyway a appliqué de nouvelles migrations, l'image précédente échouera sur `ddl-auto: validate`, le schéma ayant déjà avancé. Le script tente le retour, l'annonce explicitement comme non garanti et sort en erreur. Un échec de déploiement demande donc de vérifier l'état du schéma, pas seulement de relancer.

### Déploiement du frontend

`scripts/deploy-frontend.sh` réutilise le moteur `deploy-backend.sh` : les deux fichiers doivent être installés côte à côte dans `/opt/gestion-ecole/bin`. Il choisit l'archive `gestion-ecole-front-*.tar.gz` la plus récente dans `/opt/gestion-ecole/images/frontend`, met à jour `FRONTEND_IMAGE_TAG` et démarre uniquement le service Compose `gestion-ecole-front`. Les options `--dry-run`, `--force` et `--archive CHEMIN` sont disponibles. Le verrou est partagé avec le backend pour sérialiser les modifications du `.env`.

Le Compose du serveur doit déclarer `gestion-ecole-front` avec l'image `gestion-ecole-front:${FRONTEND_IMAGE_TAG}`. Toutes les variables exigées par ce Compose doivent être renseignées dans le `.env`, y compris celles du backend. Le fichier `backend.json` monté dans le front doit contenir l'origine du backend accessible sur le réseau Compose, par exemple `{"apiUpstream":"http://backend:8080"}`.

Depuis la racine du dépôt sur le serveur :

```sh
install -D -m 750 scripts/deploy-backend.sh /opt/gestion-ecole/bin/deploy-backend.sh
install -D -m 750 scripts/deploy-frontend.sh /opt/gestion-ecole/bin/deploy-frontend.sh
/opt/gestion-ecole/bin/deploy-frontend.sh --dry-run
# Après vérification :
/opt/gestion-ecole/bin/deploy-frontend.sh
```

Pour automatiser les arrivées d'archives :

```sh
install -D -m 644 scripts/systemd/gestion-ecole-frontend-deploy.service /etc/systemd/system/
install -D -m 644 scripts/systemd/gestion-ecole-frontend-deploy.path /etc/systemd/system/
install -D -m 644 scripts/systemd/gestion-ecole-frontend-deploy.timer /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now gestion-ecole-frontend-deploy.path gestion-ecole-frontend-deploy.timer
```

Journal : `journalctl -u gestion-ecole-frontend-deploy.service -f`. L'état sain du front vérifie son serveur web ; il ne garantit pas que l'API backend répond.

Entrées `.env` attendues, en plus de celles du service `postgres` (`POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`) et de Jenkins (`JENKINS_AGENT_SECRET`, `DOCKER_GID`) :

| Variable | Obligatoire | Défaut | Usage |
|---|---|---|---|
| `BACKEND_IMAGE_TAG` | oui | — | Tag de l'image chargée, au format `<sha12>-<build>` |
| `JWT_SECRET` | oui | — | Signature des jetons |
| `SMTP_USERNAME` | oui | — | Adresse du compte SMTP (adresse Gmail complète) |
| `SMTP_PASSWORD` | oui | — | Mot de passe d'application du compte SMTP |
| `INVITATION_SCHEME` | oui | — | Schéma des liens d'invitation |
| `INVITATION_HOST` | oui | — | Hôte des liens d'invitation |
| `INVITATION_PORT` | oui | — | Port des liens d'invitation |
| `CORS_ALLOWED_ORIGINS` | oui | — | Origines autorisées à appeler l'API |
| `ORANGE_SMS_CLIENT_ID`, `ORANGE_SMS_CLIENT_SECRET` | non | vide | Compte Orange SMS ; sans lui, aucun SMS ni connexion par téléphone |
| `ORANGE_SMS_SENDER`, `ORANGE_SMS_SENDER_NAME` | non | vide | Numéro d'envoi (`+237…`) et nom affiché attribués par Orange |
| `SMS_MAX_CODES_PER_HOUR` | non | `500` | Plafond de codes de connexion envoyés par heure |
| `ONLINE_PAYMENT_ENCRYPTION_KEY` | non | vide | 32 octets en Base64 (`openssl rand -base64 32`). Chiffre les clés Notch Pay des écoles ; vide, le paiement en ligne reste fermé. À conserver : la perdre oblige les écoles à ressaisir leur clé |
| `ONLINE_PAYMENT_TEST_KEYS_ALLOWED` | non | `false` | Accepte les clés de test Notch Pay. Jamais en production : les versements seraient fictifs |
| `DOCUMENTS_CLIENT_URL` | non | adresse des invitations | Adresse du site imprimée dans les QR codes et utilisée au retour d’un paiement |
| `BACKEND_BIND_IP` | non | `127.0.0.1` | Interface de publication de l'API |
| `BACKEND_PORT` | non | `8080` | Port hôte de l'API |
| `BACKEND_CONFIG_DIR` | non | `./backend-config` | Dossier de la configuration externe |

Les variables obligatoires du service `backend` utilisent la syntaxe `${VAR:?message}` : Compose refuse de démarrer avec un message explicite si l'une manque. C'est volontaire, puisque Spring Boot, lui, laisserait passer un placeholder non résolu.

À savoir sur les variables manquantes : la liaison relâchée de Spring Boot n'échoue pas sur un placeholder non résolu, elle le laisse littéral. Si `POSTGRES_DB` manque, le démarrage échoue bien, mais sur une erreur de connexion citant une base nommée `${POSTGRES_DB}`. Vérifier le `.env` en premier.

### Accès HTTPS

`deploy/https/` place Caddy devant `gestion-ecole-front`. Caddy obtient et renouvelle le certificat ; le front relaie toujours `/api/` vers le backend, qui reste en HTTP sur le réseau Compose. Prérequis : Docker Compose 2.24.4 ou plus récent, ports 80 et 443 ouverts, `SITE_HOST` résolu vers le serveur.

Sans nom de domaine, `77-216-209-118.sslip.io` désigne l'adresse IP du serveur. Ce nom dépend d'un service tiers : le réserver à la phase provisoire.

Entrées du `.env` :

```dotenv
SITE_HOST=77-216-209-118.sslip.io
INVITATION_SCHEME=https
INVITATION_HOST=77-216-209-118.sslip.io
INVITATION_PORT=443
CORS_ALLOWED_ORIGINS=https://77-216-209-118.sslip.io
```

Copier `Caddyfile` et `docker-compose.override.yml` à côté du `docker-compose.yml` du serveur, puis :

```sh
docker compose config --quiet
docker compose up -d backend gestion-ecole-front caddy
docker compose logs --tail 50 caddy
```

- Compose fusionne `docker-compose.override.yml` automatiquement : les scripts de déploiement en tiennent compte. `SITE_HOST` doit donc rester dans le `.env`.
- Le volume `caddy_data` contient les certificats : ne pas le supprimer.
- Changement de domaine : modifier ces cinq lignes du `.env`, relancer la commande `up`, puis régénérer l'application mobile avec la nouvelle `API_BASE_URL` et `DOCUMENT_SITE_URLS` contenant la nouvelle et l'ancienne adresse du site, pour que les documents déjà imprimés restent vérifiables.
- Retour en HTTP : `docker compose rm -sf caddy`, retirer `docker-compose.override.yml`, rétablir le `.env`, puis `docker compose up -d backend gestion-ecole-front`.

## 4. Périmètre fonctionnel

### 4.1 Gestion de l’établissement

- Création et paramétrage d’un établissement.
- Informations légales, contacts et logo.
- Sites ou campus si l’offre le permet.
- Années scolaires, périodes, classes et matières.
- Série facultative par classe (par exemple « Scientifique » ou « Littéraire »), définie librement dans les routes existantes de création et modification des classes via `series`. Plusieurs classes peuvent porter le même libellé ; les classes sans série restent possibles. La liste, la fiche de classe et les classes du dashboard exposent cette information.
- Classes et salles : une classe peut être créée sans salle, seule ou par lot de 1 à 100, avec `POST .../classes` ou `POST .../classes/bulk`. Les salles sont créées séparément sous `classes/{schoolClassId}/classrooms` avec les permissions de gestion des classes ; aucune salle `DEFAULT` n’est ajoutée automatiquement. Une inscription, un changement de salle, les présences, les emplois du temps et l’affectation d’enseignants nécessitent au moins une salle active ; l’API renvoie une erreur métier explicite si la classe n’en possède aucune. Le contenu pédagogique en ligne reste au niveau classe/matière et ne nécessite pas de salle. Une salle doit avoir une capacité maximale positive. Une salle pleine refuse les inscriptions et transferts entrants ; sa capacité ne peut pas être réduite sous l’effectif inscrit. Une inscription annuelle référence une salle ; si plusieurs salles sont actives, `classroomId` doit être choisi explicitement. Le changement de salle dans la même classe conserve l’inscription, ses présences et ses frais. La liste des élèves d’une classe accepte le filtre `classroomId`. Ces groupes d’élèves ne représentent pas un inventaire de locaux physiques partagés.
- Calendrier scolaire et jours non ouvrés.
- Emplois du temps quotidiens et hebdomadaires par salle/groupe, avec duplication vers une autre salle.
- Gestion des utilisateurs, invitations, rôles et désactivation d’accès.

L’API des emplois du temps est exposée sous `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/timetable`. Chaque créneau hebdomadaire associe la salle/groupe, une matière affectée à sa classe, un enseignant facultatif, un jour, des heures et une période de validité. Un `roomCode` facultatif désigne un local physique partagé, distinct du groupe d’élèves. La consultation comprend le modèle hebdomadaire et les vues `/day?date=...` et `/week?date=...`. Les jours non ouvrés sont configurables pour l’année sous `/school-years/{academicYearId}/timetable/non-working-days` et retirent les occurrences des vues datées. Ils ne libèrent pas les réservations du modèle hebdomadaire pour le contrôle des conflits.

`POST .../timetable/copy` duplique les créneaux vers une salle de la même école et année. Par défaut, les enseignants et locaux physiques restent à affecter ; des options permettent de les conserver ou de réaffecter les enseignants. Le remplacement de la destination est explicite, soumis au droit de suppression et atomique. Les chevauchements sont refusés pour une même salle/groupe, un même enseignant ou un même local physique, y compris entre années qui se recouvrent. Deux salles distinctes d’une même classe peuvent avoir cours simultanément avec des ressources différentes. Les comptes du personnel doivent disposer des permissions `can_timetable_*` et de `SCHOOL_MANAGEMENT`. Les rôles et permissions sont revérifiés en base. Ces emplois du temps récurrents restent distincts des séances ponctuelles de cours à distance ; le contrat détaillé est dans `doc-api.md`.

### 4.2 Élèves, parents et inscriptions

- Fiche élève avec numéro interne généré automatiquement et informations utiles à l’établissement. Le numéro est unique et immuable. Un champ Santé facultatif (`healthNotes`, 4 000 caractères) est disponible à la création et à la modification, dans une zone multiligne.
- Un ou plusieurs parents/tuteurs par élève. Email, téléphone et boîte postale, avec relation Père, Mère, Oncle, Tante, Frère/sœur ou Autre. Téléphone, boîte postale et relation sont propres au lien tuteur–élève et peuvent être modifiés avec `can_guardian_update`, comme le nom et l’email du tuteur, communs à tous ses enfants. L’email n’est plus modifiable dès que le tuteur a un compte, ni l’identité d’un tuteur partagé avec un autre établissement.
- Un parent/tuteur peut être lié à plusieurs enfants.
- Toute personne peut être tuteur, sans condition de parenté ni restriction liée à son rôle : nouveau contact, tuteur existant, membre du personnel ou administrateur d’établissement. Un compte existant est réutilisé avec ses rôles et son mot de passe conservés ; l’accès tuteur s’ajoute à ses fonctions dans l’établissement.
- Inscription à une année, une classe et une salle unique de cette classe.
- L’inscription n’encaisse rien : elle crée, dans la même transaction, les créances des frais actifs applicables à l’élève (année, classe ou frais individuels), avec leur modèle de paiement. Elles apparaissent alors dans Finances › Encaissement, où se fait le versement. Un paiement joint à l’inscription est refusé (`ENROLLMENT_PAYMENT_NOT_ALLOWED`). Avant confirmation, les frais configurés qui s’appliquent à l’élève deviennent déjà dus, quel que soit leur type : les frais communs dès sa création dans le parcours, ceux de la classe dès son choix. Ils peuvent être encaissés avant l’inscription. Si la classe envisagée change, les frais non engagés de l’ancienne classe sont retirés. Un frais récurrent, ou dont le modèle dépend d’une classe encore inconnue, attend l’inscription.
- E-mails (invitations, compte parent, admissions, mot de passe, certificat) : présentation commune en HTML avec version texte, au nom de l’école concernée. Tout nouvel e-mail passe par `shared/mail/BrandedMailSender` et `MailContent`, qui échappent les valeurs saisies. Le nom affiché de l’expéditeur est « École via Gestion École », sauf si la variable d’adresse d’expéditeur en contient déjà un (`Nom <adresse>`).
- Certificat de scolarité en PDF (JasperReports, `src/main/resources/reports/enrollment-certificate.jrxml`) pour une inscription active, téléchargeable ou envoyé par e-mail aux seuls tuteurs liés à l’élève. Il exige que les types de frais choisis par l’école (l’inscription au départ) soient soldés ; la version envoyée porte les initiales de l’administrateur de l’établissement. Contrats dans `doc-api.md`.
- Historique des inscriptions et changements de classe. Une annulation administrative tracée conserve les paiements, ferme les soldes non réglés et libère la capacité ; les remboursements restent explicites. L’élève peut être réinscrit la même année : l’ancienne inscription reste visible, les paiements conservés sont déduits et le reste dû est rouvert.
- Consultation par les parents/tuteurs de toutes les années scolaires actives des établissements de leurs enfants liés, via la route existante de liste des années scolaires.
- Statut du dossier : préinscrit, actif, transféré, sorti ou archivé.
- Import CSV asynchrone d’élèves avec leur classe et leur tuteur (500 par fichier, tout ou rien, rapport d’erreurs par ligne). Une salle inexistante, non précisée ou pleine ne bloque pas l’import : l’élève est inscrit dans sa classe et affecté plus tard à une salle. Les frais applicables restent dus sans paiement immédiat, contrairement à l’inscription manuelle. Format, règles et suivi dans `doc-api.md`. Export autorisé.
- Rattachement par lot à une salle d’élèves déjà inscrits dans la classe (élèves importés sans salle ou à déplacer dans la même classe) : candidats paginés avec leur éligibilité, lot tout ou rien, sans inscription, créance ni paiement. Les frais bloquants dus de l’ordre de paiement empêchent le rattachement. Les salles exposent `occupiedSeats` et `remainingSeats`, les classes `unassignedStudentCount`. Contrat client dans [docs/contrat-api-rattachement-salle.md](docs/contrat-api-rattachement-salle.md).

### 4.3 Frais scolaires et encaissements

- Catalogue de types de frais par établissement : chaque création d’année scolaire garantit, dans la même transaction, les six types système Préinscription, Inscription, Scolarité, Frais d’examen, Frais de dossier et Autres, sans les dupliquer entre années. Ces types ne sont ni modifiables ni supprimables. Les types personnalisés restent créables et renommables ; leur suppression logique est autorisée uniquement si aucune définition de frais ne les utilise, y compris dans une année archivée. Chaque frais est associé à un type actif.
- Définition des frais par année, pour une ou plusieurs classes simultanément, ou pour un élève. Un même frais peut cibler plusieurs classes avec un montant et une échéance communs. Des classes peuvent être ajoutées ensuite à un frais de classes, directement ou en les cochant dans le modèle de paiement lié à ce frais : leurs élèves inscrits sont facturés aussitôt, sans modifier les créances existantes. Un frais se modifie entièrement (nom, type, description, montant, devise, portée, règlement) tant qu’aucun élève ne le doit ; ensuite, seuls le nom, la description et l’ajout de classes restent possibles.
- Création intégrée d’un frais et de ses règles de règlement via `paymentTerms` : tarif, périmètre, version par défaut et échéanciers des inscrits sont enregistrés atomiquement. Le droit `can_payment_plan_create` est requis en plus de `can_tuition_create` lorsque des règles sont fournies.
- Modalités de paiement versionnées par type de frais, avec spécialisations par grille, année, classe et nouvelle inscription/réinscription. Paiement intégral, acompte, tranches fixes/pourcentages, report et périodicité ; prévisualisation puis échéancier individuel figé à l’inscription.
- Modèles de paiement : nombre de tranches et délais, versement inférieur au montant attendu accepté, soumis à dérogation ou refusé, remise proposée, classes et élèves concernés. Le plus précis s’applique : élève nommé, frais, année, classe, type d’inscription.
- Encaissement unique dans Finances : le formulaire suit le type de frais et son modèle, retrouve ou crée l’élève pour une préinscription ou une inscription, et exige une description pour un frais « Autres ». Contrat client dans [docs/contrat-api-encaissements.md](docs/contrat-api-encaissements.md).
- Échéances, remises et ajustements tracés : le minimum financier est configurable, une modalité différée peut autoriser une inscription sans paiement immédiat. Sans modalité, le fonctionnement historique intégralité/avance explicite reste appliqué.
- Affectations automatiques ou manuelles des versements, paiements anticipés et groupés, clés d’idempotence, crédits de trop-perçu et remboursements/annulations compensatoires. Les reçus gardent leur montant et solde d’origine.
- Retard calculé séparément du règlement après délai de grâce ; notifications internes configurables par établissement, visibles par l’administration et les tuteurs actuellement liés. Aucun prélèvement ni pénalité automatique.
- Enregistrement des paiements et paiements partiels.
- Ordre de paiement facultatif des types de frais, désactivé par défaut : priorité, caractère bloquant indépendant du minimum obligatoire et validation intégrale ou des seules échéances exigibles. Configuration dans Finance > Types de frais, commune à l’établissement. Tous les encaissements contrôlent les prérequis côté serveur ; les remboursements peuvent rétablir les blocages. Migration V24, conception dans [docs/payment-order-design.md](docs/payment-order-design.md), contrats dans `doc-api.md`.
- À la création de l’établissement, cinq moyens de paiement actifs sont générés dans la même transaction : ESPECE (`CASH`), ORANGE MONEY (`ORANGE_MONEY`), MTN MOBILE MONEY (`MTN_MOBILE_MONEY`) VIREMENT BANCAIRE (`BANK_TRANSFER`) et AUTRE (`OTHER`). Une description propre au versement est obligatoire pour AUTRE sur tous les canaux d’encaissement. Ils restent configurables par l’école, avec libellés modifiables et désactivation logique sans effacer l’historique. Une répétition technique de l’amorçage ne renomme ni ne réactive les moyens existants. Aucun compte de licence ni droit financier supplémentaire n’est requis pour cet amorçage interne ; la consultation et les encaissements restent protégés par leurs contrôles habituels.
- Reçu numéroté, historique des opérations et solde restant dû. Le reçu PDF est généré par JasperReports depuis les montants historiques du paiement ; le modèle `src/main/resources/reports/payment-receipt.jrxml` est compilé en `.jasper` pendant `compile` et embarqué dans l’application.
- Liste des impayés et relances.
- Exports de suivi comptable.
- Rapports élèves et paiements dans Finance > Rapports élèves : filtres classe/salle, élève, motif/type de frais, moyen, description/référence, période et état. Soldes nets après corrections, totaux par devise, pagination et export CSV ou PDF jusqu’à 10 000 lignes. Le PDF est généré par JasperReports depuis `src/main/resources/reports/student-report.jrxml`, compilé en `.jasper` pendant `compile` et embarqué dans l’application, comme le reçu de paiement ; il porte l’en-tête de l’établissement, les filtres appliqués, des en-têtes de colonnes répétés à chaque page et les totaux par devise. Permission `can_student_report_read` avec les lectures élèves et frais ; contrats dans `doc-api.md`.
- Annulation ou correction par opération tracée, sans effacer l’historique.

L’intégration directe à un opérateur de mobile money ou à une banque dépend du pays et du fournisseur choisi. Pour le MVP, une saisie manuelle contrôlée suffit ; l’intégration pourra venir ensuite.

### 4.4 Présences et absences

- Appel journalier des élèves par salle de classe. Le champ `classroomId` est obligatoire dans le lot envoyé à l’endpoint existant `PUT .../classes/{schoolClassId}/attendance/{date}`, même pour une classe à salle unique. Tous les élèves doivent être inscrits dans la salle sélectionnée ; un lot mélangeant plusieurs salles est rejeté en entier. La consultation `GET .../attendance?date=...&classroomId=...` filtre la feuille et ses totaux par salle ; sans ce filtre, elle couvre toute la classe.
- Statuts : présent, absent, retard et absence justifiée.
- Commentaire ou motif selon les droits.
- Historique par élève et synthèse par classe.
- Notification au parent selon la configuration de l’école et les canaux disponibles.

### 4.5 Cours à distance

Le module doit permettre aux enseignants de planifier et de communiquer des cours à distance. Pour le MVP, les visioconférences reposent sur un lien externe (par exemple un outil de visioconférence choisi par l’école), afin de ne pas construire immédiatement une infrastructure vidéo.

- Planification d’une séance liée à une classe, une matière et un enseignant.
- Chaque cours ou devoir pédagogique (`LESSON` / `ASSIGNMENT`) doit être rattaché à une classe d’une année scolaire et à une matière affectée à cette classe. La matière est obligatoire à la création, à la modification et vérifiée de nouveau à la publication.
- Date, heure, durée, instructions et lien de visioconférence.
- Partage de documents ou ressources pédagogiques.
- Affichage des cours à venir et passés dans l’espace parent/élève autorisé.
- Suivi simple de participation : présence saisie par l’enseignant ou déclaration contrôlée.
- Accès au lien réservé aux personnes autorisées.
- Enregistrement du lien de replay ou d’une ressource après le cours, si l’école en fournit une.
- Notifications de création ou de modification d’une séance.

Les enregistrements vidéo, la visioconférence intégrée, le suivi automatique de connexion et les fonctions avancées de classe virtuelle sont hors MVP. Les liens et les documents doivent respecter les droits d’accès et les règles de conservation de l’établissement.

### 4.6 Communication

- Annonces de l’établissement, d’une classe ou d’un groupe ciblé.
- Notifications dans l’application.
- Préparation à l’envoi par SMS, courriel ou messagerie via des fournisseurs externes.
- Historique minimal des notifications importantes et statut d’envoi lorsque le fournisseur le retourne.

### 4.7 Notes et bulletins

Le modèle prévoit les matières, évaluations, notes, coefficients, périodes et règles de calcul configurables. Ce module peut être livré après le premier MVP si les règles locales de notation ne sont pas encore cadrées. Il ne faut pas intégrer de barème national en dur dans le code.

### 4.8 Tableaux de bord et rapports

`GET /api/v1/dashboard` fournit la vue plateforme avec `can_dashboard_read` et une habilitation de périmètre PLATFORM. La vue établissement exige `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/dashboard`, la même permission et le périmètre demandé. L’année est obligatoire, sans sélection par défaut. Le filtre `date` reste facultatif. Les blocs présences, finances et contenus suivent les fonctionnalités réellement actives de la licence. Le contrat détaillé est décrit dans `doc-api.md`.

- Effectifs par année et classe.
- Suivi des inscriptions.
- Présences et absences.
- Frais facturés, paiements reçus et soldes dus.
- État de l’abonnement logiciel de l’établissement.
- Export CSV ou tableur selon les droits.
- Filtres par période, classe, campus et statut.

## 5. Abonnements, licences et services payants

### 5.1 Recommandation de modèle commercial

- L’établissement souscrit le forfait logiciel principal.
- Le forfait peut combiner un prix de base, une tranche d’élèves actifs, des modules, un nombre de sites et éventuellement un quota de personnel.
- Les comptes parents et élèves sont de préférence inclus par défaut, pour que les familles puissent accéder aux informations essentielles.
- Des services additionnels destinés aux parents peuvent être facturés séparément, uniquement s’ils sont réellement optionnels et clairement expliqués.
- L’accès aux informations essentielles relatives à la scolarité ne doit pas dépendre d’un service payant optionnel.
- Les tarifs et taxes doivent pouvoir être configurés par pays et devise.

### 5.2 Entités commerciales

- **Offre / Plan** : modules inclus, limites, tarif, périodicité, pays ou devise applicables.
- **Abonnement** : établissement, offre, dates, état, renouvellement et conditions appliquées.
- **Licence / droit d’accès** : capacités accordées par l’abonnement (élèves actifs, sites, modules, personnel).
- **Utilisation** : décompte ou instantané périodique des quotas consommés.
- **Facture et paiement SaaS** : montant dû à l’éditeur, échéance, mode et référence du paiement.
- **Service parent optionnel** : service activable pour un parent ou un élève, avec prix, période et consentement.
- **Événement d’audit** : changements d’offre, de limites, de statut ou d’accès.

Le nombre d’élèves facturés doit être calculé selon une règle explicite, par exemple les élèves avec une inscription active pendant une période de facturation. Les dossiers archivés ou préinscrits ne doivent pas être comptés sans décision commerciale documentée.

### 5.3 Cycle de vie de l’abonnement

États possibles : TRIAL, PENDING_PAYMENT, ACTIVE, PAST_DUE, SUSPENDED, CANCELLED, EXPIRED.

- L’activation intervient après validation du paiement ou octroi explicite d’une période d’essai.
- Avant échéance, envoyer des rappels selon une politique configurable.
- Après échéance, appliquer un délai de grâce défini au contrat.
- En cas d’impayé persistant, restreindre les actions d’écriture après notification.
- Préserver au minimum un accès de consultation ou d’export pour permettre à l’école de récupérer ses données, sous réserve des règles contractuelles et légales.
- Journaliser les changements de statut et toute action manuelle de l’opérateur.

Pour la première version, l’école peut payer par virement, dépôt ou mobile money suivi manuellement par l’opérateur. Les paiements récurrents et l’intégration de paiement en ligne sont une phase ultérieure.

## 6. MVP — première version exploitable

Le MVP doit permettre à une école pilote de gérer ses opérations essentielles et à l’éditeur de contrôler l’accès au SaaS.

### Inclus dans le MVP

1. Création d’un établissement et configuration de base.
2. Gestion d’une année scolaire, des classes et des utilisateurs.
3. Gestion des élèves, parents/tuteurs et inscriptions, dont les frais applicables sont enregistrés comme dus puis encaissés dans Finances.
4. Paramétrage de la devise, des types de frais, des frais scolaires et des modes de paiement.
5. Enregistrement des paiements scolaires, reçus et soldes impayés.
6. Appel des présences par classe.
7. Espace parent web responsive ou mobile permettant de consulter les informations de ses enfants, présences, frais et annonces.
8. Planification de cours à distance avec lien externe, ressources et suivi simple de présence.
9. Abonnements SaaS avec offre, quotas, état et paiement manuel suivi par l’opérateur.
10. Tableau de bord simple et export des données principales.
11. Gestion des rôles, isolation des données entre écoles, journal d’audit des actions sensibles.
12. Paramètres de référence et création d’un établissement avec invitation de son administrateur par `ADMIN`.
13. Emplois du temps hebdomadaires par salle/groupe, avec duplication, vues quotidiennes/hebdomadaires, jours non ouvrés et détection des conflits.

14. Reprise sélective des salles de la dernière année scolaire disponible, avec classes/séries, matières et paramétrage financier uniquement (aucun report de créances, impayés ou paiements).

### Hors MVP / phases ultérieures

- Paiements automatiques intégrés à plusieurs banques ou opérateurs mobile money.
- Facturation récurrente automatisée de l’abonnement.
- Visioconférence intégrée et enregistrement vidéo hébergé.
- Notes, bulletins et calculs nationaux complexes, si les règles ne sont pas validées pour le premier pays pilote.
- Comptabilité générale complète, paie, transport, bibliothèque, cantine ou gestion des stocks.
- Mode hors ligne avancé avec synchronisation conflictuelle.
- Architecture microservices, orchestration Kubernetes ou analytique avancée.

### Critères d’acceptation MVP

- Une école ne peut consulter ni modifier les données d’une autre école, y compris en manipulant directement les identifiants d’une requête.
- Un utilisateur sans permission ne peut pas exécuter l’action correspondante via l’API.
- Le secrétariat peut inscrire un élève à une classe et associer ses tuteurs.
- Une inscription enregistre ses frais applicables comme dus, sans encaissement ; le solde est suivi dans Finances. En cas d’échec, l’inscription et ses créances sont annulées ensemble.
- Le comptable peut enregistrer un paiement partiel et le solde dû est recalculé correctement.
- Un reçu peut être retrouvé et exporté sans modifier l’historique du paiement.
- Un enseignant peut enregistrer l’appel d’une classe et le parent autorisé voit l’information.
- L’administrateur peut dupliquer un emploi du temps vers une autre salle/groupe et consulter son planning hebdomadaire ; un créneau incompatible avec la salle/groupe, l’enseignant ou le local physique est refusé, sans remplacement partiel de la destination.
- Un enseignant peut programmer un cours à distance ; seuls les utilisateurs autorisés voient son lien et ses ressources.
- L’opérateur peut activer, suspendre ou faire expirer un abonnement et consulter les quotas appliqués.
- Les paramètres locaux sont contrôlés par les valeurs et règles permises par la plateforme.
- Les erreurs importantes et opérations sensibles sont traçables.

## 7. Architecture technique cible

### 7.1 Choix d’architecture

Commencer par un **monolithe modulaire** côté serveur : une seule application Spring Boot déployable, organisée par domaines métier. Cette forme garde le déploiement et le développement simples tout en isolant les modules. Une extraction en services séparés ne sera envisagée que si un besoin opérationnel mesuré le justifie.

~~~mermaid
flowchart TB
    Staff["Angular — administration et équipe"] --> API["API REST Spring Boot"]
    Parents["Flutter — parents et élèves"] --> API
    API --> DB[("PostgreSQL")]
    API --> Files["Stockage de fichiers"]
    API --> IdP["Identité OIDC"]
    API --> Adapters["Adaptateurs : paiement, SMS, visioconférence"]
~~~

### 7.2 Technologies

| Couche | Technologie cible | Usage |
|---|---|---|
| API backend | Java 21 + Spring Boot 4.1.x | API REST, règles métier, sécurité, traitements |
| Interface équipe | Angular | Administration, direction, secrétariat, comptabilité, enseignants |
| Application mobile | Flutter | Parents et élèves ; notifications et consultation mobile ; appel et notes pour le personnel autorisé |
| Base relationnelle | PostgreSQL | Données métier, transactions et isolation des tenants |
| Migrations | Flyway | Évolution versionnée du schéma |
| Authentification | OIDC / OAuth 2.0, fournisseur compatible | Connexion, émission et validation des jetons |
| Fichiers | Stockage objet compatible S3 ou service géré | Documents pédagogiques, avatars et pièces jointes |
| Déploiement initial | Conteneur ou service applicatif géré | Environnements de développement, test et production |

Le fournisseur d’identité, de stockage, de paiement, de SMS et de visioconférence reste interchangeable derrière des interfaces d’intégration. Le choix final dépendra des pays visés, des coûts, de la disponibilité et des obligations locales.

### 7.3 Initialisation Spring Boot

Sélection recommandée dans Spring Initializr :

| Champ | Valeur initiale |
|---|---|
| Project | Maven |
| Language | Java |
| Spring Boot | 4.1.1 stable (version proposée par Initializr au 14 octobre 2026) |
| Group | com.monentreprise (à remplacer par le domaine réel) |
| Artifact / Name | gestion-ecoles-api |
| Package name | com.monentreprise.gestionecoles |
| Packaging | Jar |
| Configuration | YAML |
| Java | 21 (Java 25 est aussi envisageable si tout l’environnement cible est compatible) |

Dépendances initiales recommandées :

- Spring Web MVC / Web — API REST.
- Spring Data JPA — persistance relationnelle.
- PostgreSQL Driver — connexion PostgreSQL.
- Validation — validation des entrées.
- Flyway Migration — migrations SQL versionnées.
- Spring Security — autorisation et protection de l’API.
- OAuth2 Resource Server — validation de jetons OIDC/JWT, si l’authentification est déléguée à un fournisseur OIDC.
- Spring Boot Actuator — santé et métriques opérationnelles.
- Lombok — optionnel ; ne l’ajouter que si l’équipe souhaite l’utiliser.

Au 14 octobre 2026, Spring Boot 4.1.1 est stable ; Java 21 est compatible et Maven 3.6.3 ou plus récent est pris en charge. Selon la version sélectionnée dans Initializr, le starter web peut apparaître sous le nom Spring Web MVC. Garder les versions de dépendances gérées par Spring Boot et éviter de définir des versions individuellement sans raison documentée.

### 7.4 Organisation du backend

#### Migrations et données locales

Les migrations initiales sont regroupées avant le premier déploiement :
- `db/migration/V1__initial_schema_and_reference_data.sql` initialise le schéma et les données de référence, sans compte utilisateur ni données métier de test.
- `db/migration-local/V2__seed_local_admin_account.sql` crée uniquement le compte de développement `admin-tech` avec son rôle `ADMIN`.
- `db/migration/V3__require_learning_content_subject.sql` rend la matière obligatoire pour les cours et devoirs. Avant son application sur une base persistante, les contenus existants sans matière, y compris archivés, doivent recevoir une affectation explicite ; la migration n’invente aucune matière et ne supprime aucun contenu.
- `db/migration/V4__allow_tuition_fees_for_multiple_classes.sql` ajoute les affectations multiples des frais aux classes et reprend les anciennes affectations à une classe, sans modifier les créances ni les paiements.
- `db/migration/V5__grant_dashboard_read_to_administrators.sql` attribue `can_dashboard_read` à `ADMIN` et `ESTABLISHMENT_ADMIN`. Les autorités du serveur sont relues en base à chaque requête.
- `db/migration/V6__add_optional_class_series.sql` ajoute `series` aux classes. Les classes existantes conservent leurs données et restent sans série jusqu’à une affectation explicite.
- `db/migration/V7__add_classrooms_and_enrollment_assignment.sql` crée une salle pour chaque classe existante et y rattache ses inscriptions, sans changer leurs identifiants ni leur historique. Les clés étrangères garantissent l’appartenance de la salle à la bonne classe, année et école. `can_enrollment_update` permet de changer la salle dans une même classe ; elle est attribuée à `ESTABLISHMENT_ADMIN` (autorités relues en base à chaque requête).
- `db/migration/V8__record_enrollment_payment_decision.sql` conserve la décision d’accepter une avance et son auteur pour les nouvelles inscriptions. Les inscriptions antérieures sont conservées sans inventer de paiement ni d’auteur : `advanceAccepted` vaut `false`, `paymentDecisionBy` reste `null`. La nouvelle exigence de paiement s’applique aux créations suivantes ; les frais ajoutés après une inscription sont suivis comme de nouvelles créances.
- `db/migration/V9__add_classroom_timetables.sql` ajoute les créneaux par salle, leur provenance de copie, les jours non ouvrés et les permissions `can_timetable_read`, `can_timetable_create`, `can_timetable_update`, `can_timetable_delete`, `can_timetable_copy` attribuées à `ESTABLISHMENT_ADMIN`. Les autorités sont relues en base à chaque requête. Aucun emploi du temps de test n’est créé. L’archivage d’une salle ayant des créneaux actifs est refusé.
- `db/migration/V10__add_school_year_rollover_links.sql` conserve la provenance des classes, salles et grilles de frais reprises ; elle attribue `can_school_year_rollover` à `ESTABLISHMENT_ADMIN` (autorités relues à chaque requête). GET puis POST `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classrooms/rollover` préparent et exécutent la copie vers l’année cible. La précédente disponible peut être archivée. La reprise est atomique et répétable, les frais multiclasse sont étendus au fil des lots ; les types/modes de paiement communs à l’établissement sont réutilisés. Les échéances sont décalées et ajustables. Aucun mouvement financier ni inscription n’est repris ou créé ; les élèves déjà inscrits ne sont pas facturés automatiquement. Détails et exemples dans `doc-api.md` et `swagger.yaml`.
- `db/migration/V11__add_classroom_capacity.sql` ajoute une capacité initiale de 40 à chaque salle historique et une capacité obligatoire aux nouvelles salles.
- `db/migration/V18__unify_functional_permissions_and_data_scopes.sql` convertit les autorités historiques en permissions explicites, initialise les périmètres plateforme et conserve les autres droits existants. Les connexions ne réattribuent aucun droit supprimé. Les nouvelles routes et la correspondance exhaustive sont détaillées dans [authorization-migration.md](authorization-migration.md).
- `db/migration/V12__rename_legacy_default_classrooms.sql` remplace les anciens codes `DEFAULT` et noms « Salle principale » par des groupes ordinaires, sans changer les références.
- `db/migration/V20__add_establishment_types.sql` ajoute la table `establishment_types`, qui associe à chaque établissement un ou plusieurs cycles scolaires (`MATERNELLE`, `PRIMAIRE`, `COLLEGE`, `LYCEE`). Un groupe scolaire se décrit par le cumul de cycles plutôt que par une valeur dédiée. Les établissements existants ne reçoivent aucun cycle : la migration n’invente pas cette classification métier. Ils restent consultables et doivent être typés explicitement via `PATCH /api/v1/establishments/{establishmentId}`. Le cycle est obligatoire à la création d’un nouvel établissement.
- `db/migration/V21__decouple_school_classes_from_academic_year.sql` détache la classe de l’année scolaire : une classe devient un niveau permanent de l’établissement (« Sixième »), tandis que la salle (« Sixième A ») reste l’instance annuelle qui porte la capacité et les inscriptions. Les classes de même code présentes sur plusieurs années sont fusionnées sur la plus ancienne, et toutes leurs références — salles, inscriptions, frais, contenus, emplois du temps, affectations de matières — sont reportées sans perte. Le code de classe devient unique par établissement et la salle unique par classe, année et code. La table `school_year_rollover_classes` est supprimée : une classe permanente n’est plus recopiée d’une année sur l’autre, la reprise ne porte plus que sur les salles et la configuration financière. Les routes de gestion des classes passent de `/school-years/{academicYearId}/classes` à `/classes`.

- `db/migration/V22__protect_system_tuition_fee_types.sql` ajoute le marqueur immuable `system` aux types de frais. Les types existants restent personnalisés (`false`), sans modification de leurs identifiants, libellés, définitions de frais, créances ou paiements. Les six types système sont amorcés lors de la prochaine création d’année scolaire ; ils restent communs à l’établissement. Un conflit avec un ancien code ou libellé réservé annule intégralement la création de l’année (`409`) sans transformer le type personnalisé en type système. Les nouveaux types personnalisés ne peuvent pas utiliser les codes ou libellés réservés. Le contrat détaillé figure dans `doc-api.md`.

- `db/migration/V23__add_payment_plans_and_individual_schedules.sql` ajoute les modalités versionnées, échéanciers individuels, affectations de paiements, corrections, crédits, événements et rappels internes. Les créances et paiements historiques sont repris sans changer leurs montants ni reçus. Les inscriptions restent actives par défaut ; leur annulation devient explicite et tracée. Les permissions `can_payment_plan_*`, `can_payment_schedule_*`, `can_payment_allocate`, `can_payment_refund`, `can_payment_reminder_update` et `can_enrollment_cancel` sont attribuées à `ESTABLISHMENT_ADMIN`, sans privilège implicite. Conception : [docs/payment-schedules-design.md](docs/payment-schedules-design.md). Contrats et exemples : `doc-api.md` et `swagger.yaml`.

V25 (`db/migration/V25__extend_student_guardian_and_payment_details.sql`) ajoute les notes de santé, les contacts/relations des liens tuteur–élève, la description des paiements, le moyen AUTRE manquant dans les établissements existants et les permissions explicites de modification des contacts et de reporting. Aucune valeur médicale, parenté ou description historique n’est inventée.

V26 (`db/migration/V26__support_student_csv_import.sql`) rend facultatif l’e-mail des tuteurs (toujours unique s’il est renseigné), ajoute le suivi des imports d’élèves et de leurs erreurs, et attribue `can_student_import` à `ESTABLISHMENT_ADMIN`. Le fichier importé n’est pas conservé ; un import interrompu par un arrêt est clos au démarrage, ce qui suppose une seule instance du backend.

V27 (`db/migration/V27__add_enrollment_certificate_permissions.sql`) ajoute `can_enrollment_certificate_read` et `can_enrollment_certificate_send`, attribuées à `ESTABLISHMENT_ADMIN`.

V28 (`db/migration/V28__add_establishment_city.sql`) ajoute la ville facultative de l’établissement, imprimée dans la mention « Fait le … à … » du certificat envoyé par e-mail. Elle reste vide pour les établissements existants.

V29 (`db/migration/V29__allow_enrollment_without_classroom.sql`) rend facultative la salle d’une inscription, pour les seuls élèves importés avant la création des salles, et ajoute à l’import le nombre d’élèves à affecter. L’inscription manuelle exige toujours une salle.

V30 (`db/migration/V30__extend_payment_models.sql`) permet à un modèle de paiement de viser plusieurs classes et des élèves nommés, ajoute la description des frais (obligatoire pour « Autres ») et limite l’unicité du nom d’un frais individuel à son élève. La classe des modèles existants est reprise.

V31 (`db/migration/V31__add_late_attendance_and_student_health_permission.sql`) accepte le statut de présence `LATE` et crée `can_student_health_read`, attribuée aux rôles qui avaient déjà `can_student_update`. Les autres lecteurs de fiches ne voient plus les notes de santé.

V32 à V39 ajoutent : compteurs d'échecs de connexion partagés entre instances (V32), repérage des employés fermés avec leur école (V33), campus (V34), statuts de dossier et historique (V35), journal d'audit (V36), annonces et messagerie (V37), séances à distance (V38), abonnements, factures et paiements SaaS (V39). Aucune donnée n'est inventée pour les écoles existantes : ni campus, ni historique de statut, ni abonnement. Une école sans abonnement garde le fonctionnement de sa licence.

V40 (`db/migration/V40__allow_enrollment_after_cancellation.sql`) autorise une nouvelle inscription après une annulation dans la même année, avec une seule inscription active par élève et par année. V41 (`db/migration/V41__generate_employee_numbers.sql`) crée la séquence des matricules du personnel, désormais attribués par le serveur (`EMP-` et huit chiffres) ; les matricules existants sont conservés.

V42 (`db/migration/V42__add_teacher_role_and_staff_calendar.sql`) ajoute le rôle modèle `TEACHER` (« Enseignant »), à attribuer par le poste : consultation des classes, matières, élèves, inscriptions, emploi du temps et calendrier, saisie des présences, cours, devoirs et séances à distance. Il ne donne accès ni aux finances, ni aux notes de santé, ni au personnel, ni à la messagerie partagée avec les parents. Ses droits valent pour toutes les classes de l’école : aucune restriction aux seules classes de l’enseignant n’existe. `STAFF` reçoit la lecture de l’année et de ses périodes ; `PARENT` est inchangé. Une école qui avait créé son propre rôle `TEACHER` le garde, et le rôle modèle n’est alors pas créé.

V43 (`db/migration/V43__require_fee_types_for_certificate.sql`) ajoute `certificate_required` aux types de frais : ces types doivent être soldés avant la délivrance du certificat de scolarité. Le type système « Inscription » est exigé d’office dans chaque établissement, qui peut changer ce choix.

V49 (`db/migration/V49__add_missing_lookup_indexes.sql`) ajoute des index sur les paiements, échéances, rappels et inscriptions ; les écritures sur ces tables attendent la fin de leur création. V50 (`db/migration/V50__add_saas_payment_idempotency.sql`) ajoute la clé qui empêche d’enregistrer deux fois un paiement d’abonnement. V51 (`db/migration/V51__add_password_resets_and_retry_safety.sql`) crée les liens de mot de passe oublié et permet de renvoyer sans doublon un message ou un renouvellement de session.

V52 (`db/migration/V52__add_cashier_role.sql`) ajoute le rôle modèle `CASHIER` (« Caissier »), à attribuer par le poste : encaissement des frais existants, reçus, soldes, échéanciers et historique, avec la lecture des classes, élèves et inscriptions. Il ne permet ni dérogation, ni remise soumise à dérogation, ni remboursement, ni achat divers (« Autres »), ni configuration des frais (V53 lui ouvre des demandes soumises à validation). `STAFF` est inchangé. Une école qui avait créé son propre rôle `CASHIER` le garde, et le rôle modèle n’est alors pas créé.

V53 (`db/migration/V53__add_payment_change_approvals.sql`) ajoute la double validation des opérations financières de la caisse. Le rôle `CASHIER` consulte les modèles de paiement et envoie une demande pour modifier un modèle, encaisser avec dérogation, adapter un échéancier, corriger un paiement ou rembourser un crédit. Rien n’est modifié avant l’accord d’une autre personne : l’administrateur de l’école, ou l’employé qu’il délègue. L’administrateur peut désactiver la double validation : la demande de la caisse s’applique alors aussitôt et reste tracée. Les personnes disposant déjà des droits directs (`can_payment_schedule_override`, `can_payment_refund`…) ne passent pas par une demande. Modifier un frais déjà créé n’existe pas dans l’application.

V54 (`db/migration/V54__add_technical_administrators.sql`) ajoute les administrateurs techniques et leur rôle `PLATFORM_TECHNICAL_ADMIN`, copié des droits de `ADMIN`. Une migration ultérieure qui donne une permission à `ADMIN` doit aussi la donner à ce rôle, sauf si elle est réservée au super administrateur ; `TechnicalAdminTests` vérifie cette égalité.

À la création d’un établissement, les classes et les matières du contexte camerounais correspondant aux cycles déclarés sont amorcées dans la même transaction, de façon synchrone : un établissement n’est jamais visible sans son catalogue. `COLLEGE` et `LYCEE` proposent les mêmes classes, de la Sixième à la Terminale : le collège relève du secteur privé, le lycée du secteur public. Un établissement est l’un ou l’autre, jamais les deux. Le contenu de référence est dans `schoolclasses/domain/CameroonEducationCatalog.java` et reste entièrement modifiable ensuite par l’administrateur de l’école.

Le jeu de test VOGT a été retiré : aucun établissement, élève ou licence de test n'est inséré au démarrage.
Le profil `local` utilise H2 en mémoire : arrêter puis redémarrer le processus recrée la base avec ces migrations.
La version H2 est fixée à `2.5.250` via la propriété Maven `h2.version` pour corriger l’échec des contraintes `CHECK (... IN ...)` entre plusieurs connexions présent dans `2.4.240` ([correctif H2](https://github.com/h2database/h2database/pull/4311)).
Une base persistante ayant exécuté les anciennes migrations n'est pas compatible avec cette nouvelle baseline : utiliser une base neuve, sans contourner les contrôles Flyway ni supprimer automatiquement des données.
Démarrage : `./mvnw -Plocal spring-boot:run -Dspring-boot.run.profiles=local`.

#### Structure des modules

Organisation proposée par domaines fonctionnels, à ajuster à mesure que le code évolue :

    com.monentreprise.gestionecoles
    ├── common          # erreurs, pagination, types partagés
    ├── config          # configuration de l'application
    ├── security        # identité, autorisations, contexte du tenant
    ├── school          # établissements, campus, réglages
    ├── academic        # années, périodes, classes, matières
    ├── identity        # utilisateurs, membres, rôles
    ├── student         # élèves, parents et liens familiaux
    ├── enrollment      # inscriptions et historique scolaire
    ├── attendance      # présences et absences
    ├── finance         # frais scolaires, paiements, reçus et impayés
    ├── subscription    # offres, abonnements, licences et quotas SaaS
    ├── learning        # cours à distance et ressources pédagogiques
    ├── notification    # annonces, notifications et connecteurs
    ├── reporting       # tableaux de bord et exports
    └── audit           # historique des opérations sensibles

Chaque domaine peut contenir ses propres api/controller, application/service, domain et infrastructure/repository. Les contrôleurs exposent des DTO plutôt que les entités JPA. Les règles métier ne doivent pas dépendre directement d’un fournisseur de paiement ou de visioconférence.

Dans le backend actuel, les modules sont sous `com.galactique.gestionecole` et suivent ces frontières. Le portail parent expose des informations de l’enfant après vérification du lien actif; `learning` gère les leçons/devoirs publiés et leurs pièces jointes en stockage privé; `licenses` gère les offres, périodes, suspensions et entitlements par établissement. `modules` permet à la plateforme de désactiver un module pour une ou plusieurs écoles, sans jamais étendre l’offre. La baseline inclut l’offre de référence legacy, sans attribuer de licence en l’absence d’établissement. Tout nouvel établissement nécessite une attribution explicite; aucun prix, quota ou essai n’est défini par défaut. Le contrat HTTP détaillé est maintenu dans `doc-api.md` et `swagger.yaml`.

### 7.5 Modèle de données de départ

Entités probables à préciser pendant la conception :

- School, Campus, SchoolSetting
- AcademicYear, Term, Level, Classroom, Subject
- User, SchoolMembership, Role, Permission
- Student, Guardian, StudentGuardian, Enrollment
- FeeDefinition, StudentCharge, Payment, Receipt
- Plan, Subscription, Entitlement, UsageSnapshot, SaasInvoice
- CourseSession, CourseMaterial, RemoteAttendance
- Announcement, Notification, AuditEvent

Les entités appartenant à une école portent une référence d’établissement (school_id). Les relations et requêtes doivent être bornées par ce périmètre, vérifiées dans les services et protégées par des tests d’autorisation. Une stratégie de filtrage ou de Row-Level Security en base peut compléter ces contrôles, mais ne les remplace pas.

## 8. Sécurité, qualité et exigences non fonctionnelles

- Authentification centralisée avec OIDC lorsque le fournisseur est choisi ; mots de passe et sessions ne doivent pas être gérés de façon improvisée.
- Autorisation côté serveur sur chaque ressource et chaque action.
- CORS global pour l’API : l’origine Angular est configurable par `CORS_ALLOWED_ORIGINS` (valeur locale par défaut : `http://localhost:4200`). En production, définir uniquement les origines exactes des interfaces déployées.
- Isolation des écoles vérifiée au niveau des services et des requêtes.
- Transport chiffré en HTTPS ; secrets hors du dépôt de code.
- Minimisation des données personnelles et contrôle des accès aux pièces jointes.
- Journal d’audit pour les opérations sensibles ; ne pas journaliser mots de passe, jetons ou données de paiement sensibles.
- Sauvegardes PostgreSQL régulières et procédure de restauration testée.
- Migrations de base versionnées et déployées de façon contrôlée.
- Tests unitaires des règles financières et d’abonnement ; tests d’intégration des dépôts, API et frontières de tenant.
- Contrôles de qualité automatisés dans la CI : compilation, tests et analyse statique.
- Accessibilité mobile et interface adaptée aux connexions lentes.
- Exports permettant à un établissement de récupérer les données auxquelles il a droit.
- Politique de conservation et suppression à définir selon le pays et les contrats.

Les objectifs chiffrés de disponibilité, temps de réponse, volume d’élèves, rétention et reprise après incident seront fixés après sélection d’un pays pilote et estimation de la charge attendue.

## 9. Plan de réalisation indicatif

### Phase 0 — Cadrage

- Choisir le pays pilote et valider le calendrier et les programmes concernés.
- Confirmer les rôles, les processus réels d’inscription et de caisse.
- Définir les forfaits initiaux et la règle de calcul des quotas.
- Choisir l’approche OIDC et les premiers services externes.
- Définir les maquettes et le parcours d’un établissement pilote.

### Phase 1 — Socle MVP

- Projet Spring Boot, migrations, sécurité, tenant et gestion des écoles.
- Angular pour l’administration et les équipes.
- Dossiers élèves, inscriptions et paramètres académiques de base.
- Frais, paiements manuels, reçus et impayés.
- Présences, annonces et notifications dans l’application.
- Cours à distance via liens externes et partage de ressources.
- Abonnements SaaS et administration des quotas.
- Flutter pour l’accès parent aux fonctions prioritaires.
- Exports, journal d’audit, sauvegardes et déploiement pilote.

### Phase 2 — Consolidation

- Notes et bulletins après validation des règles du pays pilote.
- Paiements en ligne ou mobile money selon les intégrations retenues.
- Notifications SMS/courriel et rapprochement des paiements.
- Indicateurs de gestion plus avancés et amélioration de l’expérience mobile.

### Phase 3 — Extension

- Nouveaux pays, programmes, devises et moyens de paiement.
- Fonctions hors ligne ciblées si la connectivité l’exige.
- Modules optionnels : transport, cantine, bibliothèque ou autres besoins validés.
- Évolution vers des services séparés uniquement si la charge, la disponibilité ou l’organisation des équipes le justifie.

## 10. Décisions à prendre avant le développement détaillé

1. Quel pays sera le premier pays pilote ?
2. Le MVP vise-t-il maternelle, primaire, secondaire, ou un segment plus restreint ?
3. Les notes et bulletins sont-ils indispensables au premier pilote ?
4. Quel est le volume visé par école et le mode de calcul des élèves facturés ?
5. Quels forfaits, modules et services parent optionnels seront commercialisés ?
6. Quel fournisseur d’identité, d’hébergement de fichiers, de SMS et de visioconférence est acceptable ?
7. Quels opérateurs de paiement/mobile money doivent être considérés en priorité ?
8. Le paiement des frais scolaires doit-il rester enregistré manuellement au lancement ?
9. Quels besoins hors ligne sont indispensables dans les zones ciblées ?
10. Quelles règles locales s’appliquent aux données des mineurs, à leur hébergement, à leur durée de conservation et à leur suppression ?

## 11. Références techniques

- [Spring Initializr](https://start.spring.io/)
- [Spring Boot — documentation de référence](https://docs.spring.io/spring-boot/reference/)
- [Spring Boot — exigences système](https://docs.spring.io/spring-boot/system-requirements.html)
- [Angular — documentation](https://angular.dev/)
- [Flutter — documentation](https://docs.flutter.dev/)

---

Ce README est le document de référence initial. Les éléments marqués comme décisions à prendre doivent être confirmés avant de figer les règles commerciales, réglementaires et les intégrations externes.

