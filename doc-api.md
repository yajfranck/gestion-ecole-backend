# Documentation API

Le contrat OpenAPI/Swagger maintenu pour cette API se trouve dans [`swagger.yaml`](swagger.yaml).

Base URL locale : `http://localhost:8080/api/v1`

Les endpoints de l’API applicative sont versionnés dans l’URI (`/api/v1`). Cette refactorisation du backend en cours de développement ajuste le contrat `/api/v1` ; les clients doivent migrer les routes signalées ci-dessous.

Les réponses sont au format JSON, sauf indication contraire. Flyway crée le schéma et les rôles; le compte local est seedé uniquement avec le profil `local`. En production, `admin-tech` est provisionné séparément par `scripts/provision-admin-tech.sql` après l’application des migrations.

## Règles communes d’autorisation et de périmètre

Chaque méthode REST sensible déclare sa permission `can_*` avec `@PreAuthorize`. Aucun rôle administrateur ne remplace une permission et aucun administrateur n’est exempté des licences. Les autorités effectives sont relues en base à chaque appel JWT et limitées aux rôles du rattachement demandé ; une révocation reste effective avec un JWT déjà émis.

Le périmètre plateforme est attribué explicitement dans `security_role_scopes` (`scope_code = PLATFORM`), indépendamment des permissions. Une permission ne donne pas accès à un autre établissement. Une habilitation plateforme ne donne pas de permission fonctionnelle. Les comptes doivent être actifs et non verrouillés ; les années et ressources doivent appartenir au contexte demandé. Les liens parent/enfant et les licences sont toujours contrôlés.

Les identifiants de chemin sont des UUID, sauf `licenseId` (entier). `academicYearId` représente l’année scolaire. Lorsqu’une ressource est annuelle, l’établissement et l’année sont obligatoires ; aucune année par défaut n’est choisie. Les dossiers élèves et les paramètres communs à l’école restent indépendants de l’année. JWT absent/invalide ou compte désactivé/verrouillé : `401` ; permission, licence ou habilitation manquante : `403` ; ressource ou année absente, inactive ou étrangère au contexte : `404` (un refus de périmètre peut être rendu `403`). Entrée invalide : `400` ; conflit métier : `409`.

La correspondance complète des routes, des anciennes autorisations et des permissions actuelles figure dans [authorization-migration.md](authorization-migration.md). Appliquer Flyway V18 avant ce backend. Les anciennes routes du personnel et les routes annuelles sans contexte sont retirées ; les clients doivent utiliser les chemins ci-dessous. Connexion, renouvellement, déconnexion et acceptation d’invitation restent publics et valident leurs secrets propres.

## Authentification

### `POST /api/v1/login`

Authentifie un compte et retourne un jeton d’accès JWT signé en HS256 ainsi qu’un refresh token opaque. Cette route est accessible sans jeton.

**Requête** (`application/json`) :

```json
{
	"login": "admin-tech",
	"password": "<mot-de-passe-local>"
}
```

Le compte `admin-tech` est créé uniquement avec les migrations locales; il n’existe pas automatiquement en production.

| Champ | Type | Contraintes |
| --- | --- | --- |
| `login` | string | Obligatoire, non blanc, 100 caractères maximum. Correspond au nom d’utilisateur. |
| `password` | string | Obligatoire et non blanc. |

**Succès `200 OK`** (`application/json`) :

```json
{
	"accessToken": "<jwt>",
	"tokenType": "Bearer",
	"expiresIn": 900,
	"refreshToken": "<refresh-token>",
	"refreshExpiresIn": 2592000,
	"authorization": {
		"permissions": ["can_student_read", "can_tuition_read"],
		"platformScope": false,
		"platformPermissions": [],
		"establishmentPermissions": {"<uuid-etablissement>": ["can_student_read", "can_tuition_read"]},
		"disabledModules": {"<uuid-etablissement>": ["TIMETABLE"]}
	}
}
```

`authorization` décrit les droits effectifs, pour que le client adapte ses écrans sans décoder le JWT ni déduire les droits des rôles :

- `permissions` : union de tous les contextes du compte ;
- `platformScope` et `platformPermissions` : habilitation plateforme et permissions qui en viennent. Elles valent dans tous les établissements ;
- `establishmentPermissions` : permissions par établissement accessible, écoles des enfants d’un tuteur comprises. Pour un compte plateforme, la liste se limite à ses propres emplois. Les permissions des modules désactivés n’y figurent pas ;
- `disabledModules` : modules désactivés par la plateforme, pour les seules écoles concernées (voir « Modules par établissement »).

Cet instantané n’accorde rien : le serveur relit les droits en base à chaque requête. Il est renouvelé par `POST /api/v1/refresh`.

`expiresIn` et `refreshExpiresIn` sont des durées en secondes. Par défaut, le JWT d’accès expire après 900 secondes (15 minutes) et le refresh token après 2 592 000 secondes (30 jours). Le refresh token est opaque et ne doit pas être journalisé. Le client doit le remplacer à chaque renouvellement.

**Erreurs** :

| Statut | Cause |
| --- | --- |
| `400 Bad Request` | Corps JSON absent/invalide ou violation des contraintes de validation. |
| `401 Unauthorized` | Identifiants invalides. La réponse est vide. |
| `429 Too Many Requests` | Trop d’échecs en 15 minutes, que le compte existe ou non : 10 pour cet identifiant depuis cette adresse IP, 100 pour cet identifiant toutes adresses confondues, ou 100 depuis cette adresse IP. L’en-tête `Retry-After` donne l’attente en secondes. Le compteur est en base : il est commun à toutes les instances et survit à un redémarrage. |

Une connexion réussie ou une réinitialisation du mot de passe remet à zéro les compteurs de l’identifiant, pas celui de l’adresse IP. Les seuils se règlent avec `app.security.login.max-failures`, `max-failures-per-login`, `max-failures-per-address` et `failure-window`.

L’adresse IP vient de `X-Forwarded-For`, lu seulement si la requête arrive d’un proxy situé sur un réseau privé (`server.forward-headers-strategy: native`). Une adresse privée est celle d’un proxy qui ne transmet pas cet en-tête : elle n’est pas limitée, seuls les seuils par identifiant s’appliquent. En IPv6, un réseau `/64` compte pour une adresse.

Pour appeler une route protégée, transmettre le jeton reçu dans l’en-tête :

```http
Authorization: Bearer <accessToken>
```

Les routes protégées requièrent une authentification. La session est sans état.

### `POST /api/v1/refresh`

Renouvelle le JWT d’accès à partir d’un refresh token. Cette route n’exige pas de JWT d’accès, car celui-ci peut être expiré; le refresh token fourni dans le corps est l’identifiant d’authentification. Chaque appel réussi invalide l’ancien refresh token et en retourne un nouveau.

**Requête** (`application/json`) :

```json
{
	"refreshToken": "<refresh-token>"
}
```

**Succès `200 OK`** : retourne le même format que `POST /api/v1/login`.

**Erreur `401 Unauthorized`** : refresh token absent de la base, expiré, déjà utilisé ou associé à un compte désactivé/verrouillé. La réutilisation d’un ancien token révoque les refresh tokens encore actifs de sa famille.

**Nouvel essai** : pendant 60 secondes après son renouvellement, l’ancien token reste échangeable, pour une réponse perdue ou deux onglets simultanés. Cette tolérance ne s’applique plus après une déconnexion, un changement ou une réinitialisation du mot de passe.

### `POST /api/v1/logout`

Termine la session côté serveur en révoquant le refresh token fourni et ceux de sa famille. Route publique, sans JWT. Corps identique à `POST /api/v1/refresh`.

Réponse `204 No Content`, y compris pour un token inconnu ou déjà révoqué ; `400` si le token est absent ou blanc. Le JWT d’accès déjà émis reste valable jusqu’à son expiration (15 minutes au plus) : le client doit l’effacer.

### `POST /api/v1/password-resets`

Mot de passe oublié. Route publique. Corps : `{"email":"awa@example.org"}`.

Réponse `202 Accepted`, identique que l’adresse ait un compte ou non ; l’e-mail part ensuite, seulement vers un compte actif et trois fois par heure au plus. `400` si l’adresse est invalide ; `429` avec `Retry-After` au-delà de 30 demandes par heure depuis une adresse IP ; `503` si trop d’envois sont en attente.

Le lien reçu, `/reset-password#token=…`, est à usage unique et valable une heure. Un changement de mot de passe ou d’adresse du compte l’annule.

### `POST /api/v1/password-resets/confirm`

Route publique. Corps : `{"token":"…","password":"…"}`.

Réponse `204 No Content` : le mot de passe est remplacé, toutes les sessions sont fermées et le blocage dû aux échecs de connexion est levé pour cet identifiant. `400` si le mot de passe a moins de 12 caractères ou plus de 72 octets UTF-8 ; `401` si le lien est invalide, expiré ou déjà utilisé.

### `PUT /api/v1/user/me/password`

Requiert `can_user_change_password`. Change le mot de passe du compte authentifié. Le mot de passe actuel doit être fourni et vérifié; le nouveau doit contenir au moins 12 caractères et ne pas dépasser 72 octets UTF-8. La réponse ne révèle pas si le compte existe lorsque le mot de passe actuel est erroné.

```json
{
	"currentPassword": "<mot-de-passe-actuel>",
	"newPassword": "<nouveau-mot-de-passe>"
}
```

Réponse `204 No Content`. Un mot de passe actuel incorrect renvoie `403 Forbidden`; un nouveau mot de passe trop court, trop long ou identique à l’actuel renvoie `400 Bad Request`. Les mots de passe sont stockés avec BCrypt et les refresh tokens actifs du compte sont révoqués. Le JWT utilisé pour l’appel reste valide jusqu’à son expiration normale, 15 minutes maximum par défaut.

## Administration de la sécurité

Les routes globales de comptes et rôles exigent respectivement `can_user_read` et `can_platform_role_read/create/update`, ainsi que le périmètre PLATFORM. `GET /api/v1/permission` exige `can_permission_read` et retourne le catalogue complet, même si le lecteur ne possède qu’une permission. Les rôles locaux se gèrent sous `/api/v1/establishments/{establishmentId}/roles` avec `can_role_*` et un rattachement au contexte ou une habilitation PLATFORM. Le catalogue local `/permissions` retourne également toutes les permissions ; la création ou modification d’un rôle local rejette les permissions plateforme (opérations sur les comptes globaux, rôles globaux, offres et gestion des licences, création/désactivation d’école et promotion d’administrateur). Les rôles système restent non modifiables par la route locale.

### `GET /api/v1/user`

Retourne les comptes utilisateur et leurs codes de rôles.

**Succès `200 OK`** (`application/json`) :

```json
[
	{
		"id": "e86412cd-2f24-47e1-9738-ea6d1f73aa34",
		"username": "admin-tech",
		"enabled": true,
		"locked": false,
		"createdAt": "2026-10-14T12:00:00Z",
		"updatedAt": "2026-10-14T12:00:00Z",
		"lastLoginAt": null,
		"roles": ["ADMIN"]
	}
]
```

### `GET /api/v1/role`

Retourne les rôles avec leurs permissions associées.

**Succès `200 OK`** (`application/json`) :

```json
[
	{
		"code": "ADMIN",
		"name": "Administrator",
		"description": "Default administrator role",
		"enabled": true,
		"permissions": [
			{
				"code": "can_establishment_onboard",
				"description": "Create an establishment and invite its first administrator"
			}
		]
	}
]
```

### `POST /api/v1/role`

Crée un rôle avec un code unique, un nom, une description facultative et une liste de permissions déjà présentes dans le catalogue. Requiert `can_platform_role_create` et le périmètre PLATFORM.

```json
{
	"code": "LIBRARIAN",
	"name": "Bibliothécaire",
	"description": "Accès aux ressources de bibliothèque",
	"permissionCodes": ["can_student_read"]
}
```

Réponse `201 Created` avec le rôle et ses permissions. Code déjà utilisé : `409 Conflict`; permission inconnue, liste vide ou contenu invalide : `400 Bad Request`.

### `PUT /api/v1/role/{code}`

Remplace le nom, la description et la liste complète des permissions du rôle. Le code du rôle et son état actif ne sont pas modifiables par cette route. Requiert `can_platform_role_update` et le périmètre PLATFORM.

```json
{
	"name": "Lecteur de dossiers élèves",
	"description": "Consultation des dossiers et inscriptions",
	"permissionCodes": ["can_student_read", "can_enrollment_read"]
}
```

Réponse `200 OK` avec le rôle mis à jour. Code inexistant : `404 Not Found`; permissions inconnues : `400 Bad Request`. Une liste vide est acceptée pour révoquer tous les droits d’un rôle, y compris un administrateur. Aucun droit n’est rétabli automatiquement.

`can_technical_admin_create` et `can_technical_admin_update` sont réservées à `ADMIN` : les ajouter à un rôle ou les en retirer répond `400`, à la création comme à la modification (une liste vide pour `ADMIN` est donc refusée). `PLATFORM_TECHNICAL_ADMIN` n’est pas modifiable (`400`) : ses permissions suivent celles de `ADMIN`.

Les JWT déjà émis restent cryptographiquement valides jusqu’à leur expiration ; leurs permissions effectives sont relues en base à chaque requête, donc toute révocation est immédiatement appliquée.

### `GET /api/v1/establishments/{establishmentId}/roles`

Requiert `can_role_read` et l’appartenance du demandeur à l’établissement. Retourne les rôles système consultables et les rôles personnalisés de cet établissement. Le champ `editable` vaut `false` pour un rôle système et `true` pour un rôle local.

Rôles système livrés pour une école : `ESTABLISHMENT_ADMIN`, `STAFF` (profil, annonces reçues, année et périodes), `TEACHER` (V42 : classes, matières, élèves, inscriptions, emploi du temps, présences, cours, devoirs et séances à distance), `CASHIER` (V52 : encaissement, reçus, soldes, échéanciers et historique ; V53 : modèles en lecture et demandes soumises à double validation) et `PARENT` (portail de ses propres enfants). `TEACHER` et `CASHIER` s’attribuent par les rôles d’un poste, pas comme rôles directs.

### `POST /api/v1/establishments/{establishmentId}/roles`

Requiert `can_role_create`. Crée un rôle personnalisé pour l’établissement avec les permissions choisies dans le catalogue assignable.

```json
{
	"code": "SCHOOL_LIBRARIAN",
	"name": "Bibliothécaire",
	"description": "Gestion des ressources",
	"permissionCodes": ["can_student_read"]
}
```

Réponse `201 Created`. Les codes restent uniques à l’échelle de la plateforme. Code déjà utilisé : `409 Conflict`; permissions inconnues, dupliquées ou réservées à la plateforme : `400 Bad Request`.

### `PUT /api/v1/establishments/{establishmentId}/roles/{code}`

Requiert `can_role_update`. Remplace le nom, la description et la liste complète des permissions d’un rôle personnalisé appartenant à l’établissement. Un rôle système ou un rôle d’une autre école n’est pas modifiable.

```json
{
	"name": "Bibliothécaire principal",
	"description": "Gestion et consultation des ressources",
	"permissionCodes": ["can_student_read", "can_enrollment_read"]
}
```

Réponse `200 OK`; rôle absent ou non local à l’établissement : `404 Not Found`; permission invalide ou plateforme réservée : `400 Bad Request`; demandeur hors périmètre : `403 Forbidden`.

### `GET /api/v1/establishments/{establishmentId}/permissions`

Requiert `can_permission_read` et le périmètre de l’établissement. Retourne le catalogue complet, sans filtrage selon les droits du lecteur. La validation des permissions délégables est effectuée lors de la création ou modification du rôle local.

### `GET /api/v1/permission`

Retourne le catalogue des permissions.

**Succès `200 OK`** (`application/json`) :

```json
[
	{
		"code": "can_user_read",
		"description": "Read platform users"
	}
]
```

## Établissements

### `GET /api/v1/establishments`

Requiert `can_establishment_read`. Retourne les établissements des rattachements actifs et des enfants liés du compte ; une habilitation PLATFORM explicite permet leur consultation globale. Cette permission ne modifie pas le périmètre de données.

Chaque élément est un `EstablishmentResponse` : `id`, `code`, `name`, `city`, `types`, `subsystems`, `enabled`, `createdAt` et `updatedAt`. `city` est la ville de l’établissement, `null` si elle n’est pas renseignée ; elle figure sur les certificats de scolarité envoyés par e-mail. `types` est la liste des cycles scolaires couverts, toujours triée dans l’ordre `MATERNELLE`, `PRIMAIRE`, `COLLEGE`, `LYCEE`, `NURSERY`, `PRIMARY`, `SECONDARY`, `HIGH_SCHOOL`. `subsystems` est déduit de `types` et vaut `FRANCOPHONE`, `ANGLOPHONE` ou les deux pour un établissement bilingue ; il n’est jamais fourni en entrée. Les deux listes sont vides pour les établissements créés avant l’introduction des cycles : la migration ne leur en attribue aucun, un `PATCH` explicite est nécessaire.

### `POST /api/v1/establishments`

Crée un établissement et invite son premier administrateur d’école dans une même transaction. Requiert `can_establishment_onboard` et le périmètre PLATFORM. Le nom du rôle est sans effet.

Le rôle global `ADMIN` par défaut reçoit `can_establishment_onboard` et le scope PLATFORM par la migration V19. La permission reste vérifiée par `@PreAuthorize` : un compte portant seulement `ROLE_ADMIN`, sans autorité fonctionnelle active, est refusé.

```json
{
	"code": "SCHOOL-001",
	"name": "École Exemple",
	"city": "Douala",
	"types": ["PRIMAIRE", "COLLEGE"],
	"administrator": {
		"firstName": "Alex",
		"lastName": "Exemple",
		"email": "alex@example.org"
	}
}
```

`city` est facultatif et limité à 100 caractères. `types` est obligatoire et contient au moins un cycle scolaire du Cameroun. Les valeurs couvrent les deux sous-systèmes officiels :

| Sous-système | Cycles |
|---|---|
| `FRANCOPHONE` | `MATERNELLE`, `PRIMAIRE`, `COLLEGE`, `LYCEE` |
| `ANGLOPHONE` | `NURSERY`, `PRIMARY`, `SECONDARY`, `HIGH_SCHOOL` |

Un établissement peut cumuler plusieurs cycles : un groupe scolaire se décrit par `["MATERNELLE","PRIMAIRE"]`, un établissement bilingue par `["COLLEGE","SECONDARY"]`. Le sous-système n’est pas un champ de la requête : il se déduit des cycles, ce qui rend impossible une combinaison incohérente. Les doublons sont ignorés et l’ordre reçu est sans effet : la réponse liste toujours les cycles dans l’ordre du tableau ci-dessus. Un `types` absent, `null`, vide, contenant une valeur inconnue ou cumulant `COLLEGE` et `LYCEE` renvoie `400` sans créer l’établissement ni inviter l’administrateur.

La création amorce aussi, dans la même transaction, le **catalogue scolaire camerounais** correspondant aux cycles déclarés : les classes du cycle et ses matières, avec leurs affectations. Rien n’est renvoyé en plus dans la réponse ; le catalogue se consulte via `GET /classes` et `GET /subjects`, qui exigent une licence active sur l’établissement.

La création génère également quatre moyens de paiement actifs, communs à l’établissement :

| Code | Libellé |
|---|---|
| `CASH` | `ESPECE` |
| `ORANGE_MONEY` | `ORANGE MONEY` |
| `MTN_MOBILE_MONEY` | `MTN MOBILE MONEY` |
| `BANK_TRANSFER` | `VIREMENT BANCAIRE` |

Ils sont créés de façon synchrone dans la transaction de l’établissement et de son onboarding. Un échec annule aussi ces lignes ; aucun établissement ne reste partiellement configuré. Le corps et la réponse `201` restent inchangés. Cette initialisation interne ne demande ni permission de configuration financière ni licence `TUITION`, puisqu’aucune licence n’est accordée automatiquement à l’école. Leur consultation via `GET /api/v1/establishments/{establishmentId}/payment-methods` exige ensuite `can_tuition_read`, le périmètre et la fonctionnalité `TUITION` ; elle expose `id`, `establishmentId`, `code` et `name`. Les libellés restent modifiables et la désactivation logique reste possible via les routes existantes, selon leurs permissions. Une répétition technique de l’initialisation conserve les identifiants, libellés modifiés et désactivations, sans doublons. Les établissements déjà créés ne sont pas modifiés rétroactivement et aucune nouvelle migration n’est nécessaire.


| Cycle | Classes amorcées | Nombre de matières |
|---|---|---|
| `MATERNELLE` | PS, MS, GS | 6 |
| `PRIMAIRE` | SIL, CP, CE1, CE2, CM1, CM2 | 9 |
| `COLLEGE` (privé) ou `LYCEE` (public) | 6EME, 5EME, 4EME, 3EME | 10 |
| `COLLEGE` (privé) ou `LYCEE` (public) | 2NDE, 1ERE, TLE | 12 |
| `NURSERY` | NUR1, NUR2 | 5 |
| `PRIMARY` | CLASS1 à CLASS6 | 10 |
| `SECONDARY` | FORM1 à FORM5 | 12 |
| `HIGH_SCHOOL` | LSIXTH, USIXTH | 12 |

`COLLEGE` et `LYCEE` proposent les mêmes classes, de la Sixième à la Terminale : le collège relève du secteur privé, le lycée du secteur public. Un établissement est l’un ou l’autre : déclarer les deux renvoie `400`, à la création comme à la modification. Un cumul enregistré avant cette règle reste lisible et doit être corrigé par `PATCH`. Modifier `types` par `PATCH` ne crée ni ne supprime aucune classe.

Une matière partagée par plusieurs niveaux, comme `FRANCAIS` entre la Troisième et la Seconde, n’est créée qu’une fois : son code est unique dans l’établissement. Les deux sous-systèmes gardent leurs propres matières ; un établissement bilingue reçoit `FRANCAIS` et `ENGLISH` côte à côte, et chaque classe ne reçoit que les matières de son sous-système. Ce catalogue n’est qu’un point de départ : l’administrateur peut ensuite ajouter, modifier ou archiver classes et matières par les routes de gestion correspondantes.

Réponse `201 Created` avec l’établissement et `administratorInvitation` (`employeeId`, `status: "INVITATION_SENT"`). Le premier administrateur reçoit une invitation pour définir son mot de passe. Son matricule est attribué par le serveur. L’email est unique dans l’établissement. Un compte existant actif peut recevoir un second rattachement (`status: ACCOUNT_LINKED`) sans modifier son mot de passe ; deux écoles peuvent inviter la même adresse avant la première acceptation, qui rattache alors tous ces emplois au nouveau compte ; un code d’école déjà utilisé renvoie `409 Conflict`. Si l’e-mail échoue, `503` avec `code: INVITATION_NOT_SENT` : l’établissement et la fiche de l’administrateur sont enregistrés, seule l’invitation est à renvoyer depuis le personnel.

### `PATCH /api/v1/establishments/{establishmentId}`

Requiert `can_establishment_update` et un rattachement actif au même établissement ou une habilitation PLATFORM. Aucun rôle administrateur n’est exigé ni suffisant.

```json
{"name":"École Exemple","city":"Douala","types":["PRIMAIRE","COLLEGE"]}
```

`code`, `name`, `city` et `types` sont optionnels individuellement : un champ absent reste inchangé. `null`, vide ou blanc est refusé. Le code est nettoyé, converti en majuscules et limité à 40 caractères; le nom est nettoyé et limité à 200 caractères; la ville est nettoyée et limitée à 100 caractères. `types` remplace l’ensemble des cycles au lieu de s’y ajouter : il doit être un tableau non vide de cycles connus (voir le tableau des sous-systèmes ci-dessus). `subsystems` suit automatiquement; un tableau vide, `null`, une chaîne simple, une valeur inconnue ou le cumul de `COLLEGE` et `LYCEE` renvoie `400` sans rien modifier. C’est aussi la route qui permet de typer un établissement créé avant l’introduction des cycles. La réponse `200 OK` est un `EstablishmentResponse`; `id`, `enabled` et `createdAt` ne changent pas, `updatedAt` est actualisé. Les dates de création et de modification sont générées en UTC à la microseconde, précision conservée lors de la relecture en base. Référence absente ou désactivée : `404`; identité locale hors établissement ou rôle effectif incorrect : `403`; entrée invalide : `400`; code déjà utilisé (y compris collision concurrente) : `409`.

### `DELETE /api/v1/establishments/{establishmentId}`

Désactive logiquement un établissement. Toutes ses fiches de personnel sont également désactivées et les refresh tokens de leurs comptes révoqués. Cette opération exige `can_establishment_delete` et le périmètre de l’établissement. Les comptes qui possèdent un autre rattachement actif, un rôle plateforme ou le rôle `PARENT` restent ouverts sans les rôles de cette école ; les autres sont fermés.

Réponse `204 No Content`; un établissement absent renvoie `404 Not Found`.

### `POST /api/v1/establishments/{establishmentId}/reactivation`

Réactive un établissement désactivé. Requiert `can_establishment_delete` et l’habilitation plateforme. Aucun corps. Réponse `200 OK` avec la fiche, complétée de `reactivatedEmployees` et `skippedEmployees` ; `404` si l’établissement est absent.

Les employés que la désactivation de l’établissement avait fermés sont rouverts dans la même transaction, avec les rôles de leurs emplois actifs. Un employé dont le poste est désactivé ou dont le compte est indisponible reste inactif et compte dans `skippedEmployees`. Un employé désactivé individuellement, avant ou après, n’est jamais rouvert par cette route : utiliser `POST .../employees/{employeeId}/reactivation`. Il en va de même des employés fermés avant la migration V33. Aucune invitation n’est envoyée à un employé sans compte.

## Dashboard administrateur

### `GET /api/v1/dashboard`

Retourne les agrégats plateforme avec `can_dashboard_read` et le périmètre PLATFORM. Aucun corps. La vue établissement utilise exclusivement `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/dashboard`, avec `can_dashboard_read`, un rattachement actif ou le périmètre PLATFORM, et l’année active de cet établissement. Aucun rôle administrateur n’est exigé. Les réponses JSON décrites ci-dessous restent applicables.

Le serveur recharge le compte et ses autorités actuelles à chaque appel. Le périmètre de la route détermine la vue : PLATFORM pour la route globale, rattachement actif ou habilitation PLATFORM pour la route annuelle. Aucun nom de rôle n’accorde de droit ni de priorité de vue.

Le périmètre vient exclusivement de cette identité :

- La route globale retourne `scope: "PLATFORM"`, `platform` renseigné et `establishment: null`. Elle ne retourne pas les données métier détaillées des écoles.
- La route annuelle autorisée retourne `scope: "ESTABLISHMENT"`, `platform: null` et `establishment` renseigné pour son établissement uniquement. Aucun paramètre `establishmentId` n’est pris en charge ; en transmettre un ne permet pas de changer le périmètre.

Paramètres de requête facultatifs pour la vue établissement :

| Paramètre | Format | Règle |
|---|---|---|
| `academicYearId` | UUID | Obligatoire dans le chemin de la vue établissement, appartient à son établissement. Interdit sur la vue plateforme. |
| `date` | `YYYY-MM-DD` | Journée des présences et référence des échéances impayées ; doit être comprise dans l’année sélectionnée. À défaut, date UTC courante ramenée au début ou à la fin de cette année si nécessaire. L’année est obligatoire dans le chemin de la vue établissement. |

Ces filtres sont refusés pour la vue plateforme. Fournir `date` explicitement sans année disponible est également refusé. Les données sont lues dans une transaction de consultation avec une isolation `REPEATABLE_READ` ; `generatedAt` est l’instant UTC du calcul. La date ne transforme pas la réponse en historique des encaissements : les totaux financiers incluent tous les paiements enregistrés pour les créances de l’année sélectionnée.

**Vue plateforme.** `platform` contient `totalEstablishments`, `activeEstablishments`, `disabledEstablishments`, puis les nombres d’enregistrements de licence dans chaque état : `activeLicenses`, `suspendedLicenses`, `expiredLicenses`, `upcomingLicenses`. Les licences de tous les établissements, y compris désactivés, sont comptées ; des périodes différentes d’une même école peuvent apparaître dans plusieurs compteurs. `establishmentsWithoutActiveLicense` compte les établissements actifs sans licence actuellement active rattachée à une offre active. Aucun tarif ou revenu SaaS n’est inventé à partir des frais scolaires.

**Vue établissement.** `establishment` contient :

- `id`, `name`, `academicYear` (`id`, `name`, `startsOn`, `endsOn`, ou `null` sans année).
- `license` : `state` (`ACTIVE`, `SUSPENDED`, `EXPIRED`, `UPCOMING`, `UNLICENSED`), `offerCode`, `validFrom`, `validUntil`, `features`. La période en cours prime, puis la prochaine période, puis la plus récente période passée. Une licence future ne masque pas la licence courante. `features` est vide sans période et offre actives.
- `counts` : nombres de fiches actives `students`, `employees`, `subjects` et `classes` pour l’établissement entier ; `enrollments` pour l’année sélectionnée. `classes` est passé au périmètre établissement : une classe est désormais un niveau permanent, indépendant de l’année. Les inscriptions comptées concernent des élèves et classes actifs. Ces compteurs de gestion et la licence restent consultables même sans fonctionnalité métier active.
- `classes` : liste triée par nom puis identifiant, avec `id`, `code`, `name`, `series` (libellé facultatif, `null` si aucune série), `students` (élèves actifs inscrits). Les classes actives sans élève sont incluses avec zéro.
- `attendance` : `date`, `present`, `absent`, `late` (retards, comptés à part), `justifiedAbsent` (sous-ensemble des absents), `notRecorded` (inscriptions actives sans pointage ce jour). Aucun commentaire ni identité d’élève n’est exposé. Vaut `null` si `ATTENDANCE` n’est pas actif.
- `finance` : un élément par devise, trié par devise, avec `currency`, `amountBilled`, `amountPaid`, `balance`, `overdueBalance`. Les créances et paiements historiques sont conservés dans le calcul même si l’élève ou sa classe ont été archivés. Les paiements sont agrégés par créance avant sommation pour éviter de multiplier le montant facturé en cas de paiements partiels. Une échéance est en retard si elle précède strictement `date`. Les devises ne sont jamais additionnées entre elles. Vaut `[]` sans créances et `null` si `TUITION` n’est pas actif.
- `learning` : `draftLessons`, `publishedLessons`, `draftAssignments`, `publishedAssignments` pour les classes actives de l’année ; les contenus archivés sont exclus. Vaut `null` si `LEARNING_CONTENT` n’est pas actif.

Sans année disponible, `classes` est vide, les compteurs annuels valent zéro et `academicYear` vaut `null`. Les blocs métier autorisés restent présents avec des valeurs vides/zéro ; les blocs non autorisés restent `null`. Aucun mot de passe, jeton, commentaire interne, détail de paiement ou donnée personnelle d’élève n’est exposé.

Exemple plateforme (`200 OK`) :

```json
{
	"scope": "PLATFORM",
	"generatedAt": "2026-10-17T09:00:00Z",
	"platform": {
		"totalEstablishments": 10,
		"activeEstablishments": 9,
		"disabledEstablishments": 1,
		"activeLicenses": 7,
		"suspendedLicenses": 1,
		"expiredLicenses": 2,
		"upcomingLicenses": 1,
		"establishmentsWithoutActiveLicense": 2
	},
	"establishment": null
}
```

Exemple d’appel établissement :

```http
GET /api/v1/establishments/33333333-3333-4333-8333-333333333333/school-years/22222222-2222-4222-8222-222222222222/dashboard?date=2026-10-17
Authorization: Bearer <accessToken>
```

La réponse `200 OK` utilise le même objet racine avec `scope: "ESTABLISHMENT"` et les champs décrits ci-dessus. Formats UUID/date invalides, date hors année ou filtres annuels envoyés à la route plateforme : `400 Bad Request` ; JWT absent, invalide ou expiré : `401 Unauthorized` ; compte, rôle, permission ou rattachement personnel refusé : `403 Forbidden` ; établissement désactivé ou année absente, archivée ou d’un autre établissement : `404 Not Found`. Les erreurs métier sont des `ProblemDetail` sans détails SQL.

### Années scolaires et périodes

Les années et périodes sont configurées par établissement. Les périodes ont des dates comprises dans celles de leur année et ne peuvent pas se chevaucher. Les noms et calendriers restent configurables; l’API n’impose ni trimestres ni semestres.

#### `GET /api/v1/establishments/{establishmentId}/school-years`

Requiert `can_academic_year_read` et un périmètre de gestion de cet établissement avec `SCHOOL_MANAGEMENT`, ou le lien actif parent/enfant dans cet établissement avec `PARENT_PORTAL`. Le parent reçoit explicitement cette permission par V18 ; le rôle seul ne suffit pas.

Paramètre de chemin : `establishmentId`, UUID obligatoire. Aucun corps ni paramètre de requête. Retourne toutes les années actives de cet établissement, triées par date de début décroissante, y compris les années où les enfants du parent ne sont pas inscrits. Les années archivées sont exclues. Cet accès concerne uniquement la liste ; il n’ajoute aucun droit de consultation du détail ou des périodes, de création, de modification ou d’archivage.

Réponse `200 OK` : liste de `AcademicYearResponse` (`id`, `establishmentId`, `name`, `startsOn`, `endsOn`, `enabled`, `createdAt`, `updatedAt`), ou `[]` si l’établissement n’a aucune année active.

```http
GET /api/v1/establishments/33333333-3333-4333-8333-333333333333/school-years
Authorization: Bearer <accessToken>
```

```json
[
	{
		"id": "22222222-2222-4222-8222-222222222222",
		"establishmentId": "33333333-3333-4333-8333-333333333333",
		"name": "2026-2027",
		"startsOn": "2026-09-01",
		"endsOn": "2027-06-30",
		"enabled": true,
		"createdAt": "2026-08-01T10:00:00Z",
		"updatedAt": "2026-08-01T10:00:00Z"
	}
]
```

Erreurs : UUID mal formé `400 Bad Request` ; JWT absent, invalide ou expiré `401 Unauthorized` ; permissions absentes, licence requise absente, ou parent sans enfant actif lié à l’établissement `403 Forbidden`. Pour l’accès de gestion, un établissement absent, désactivé ou hors périmètre renvoie `404 Not Found` après les contrôles de permission et de licence existants. Pour un parent sans droit de gestion, retirer le dernier lien avec un enfant de cet établissement bloque immédiatement la liste avec `403`, même avec un JWT encore valide.

#### `POST /api/v1/establishments/{establishmentId}/school-years`

Requiert `can_academic_year_create`.

```json
{
	"name": "2026-2027",
	"startsOn": "2026-09-01",
	"endsOn": "2027-06-30"
}
```

Réponse `201 Created` avec l’année créée (`AcademicYearResponse`). `establishmentId` est l’UUID de l’établissement. Le corps conserve `name`, `startsOn` et `endsOn` ; aucun montant de frais n’est demandé.

La même transaction garantit la présence des six types système du catalogue de l’établissement : Préinscription (`PREINSCRIPTION`), Inscription (`INSCRIPTION`), Scolarité (`SCOLARITE`), Frais d’examen (`EXAMEN`), Frais de dossier (`DOSSIER`) et Autres (`AUTRES`). Ils sont actifs, portent `system: true` et ne sont ni modifiables ni supprimables. Les créations d’années suivantes réutilisent leurs identifiants : le catalogue reste commun à l’établissement. Aucun montant, échéance, créance ni paiement n’est créé automatiquement. Les types sont consultables via `GET .../tuition-fee-types` avec la permission de lecture correspondante.

L’initialisation fait partie de la création d’année et ne requiert ni `can_tuition_fee_type_create` ni la fonctionnalité `TUITION` ; elle reste soumise à `can_academic_year_create`, au périmètre de l’établissement et à la fonctionnalité `SCHOOL_MANAGEMENT`. JWT absent ou invalide : `401` ; permission/licence manquante : `403` ; établissement absent, désactivé ou hors périmètre : `404` ; dates ou corps invalides : `400`. Nom d’année déjà utilisé ou ancien type personnalisé occupant un code/libellé réservé : `409 Conflict`. Dans ce dernier cas, l’année et tous les nouveaux types de cette tentative sont annulés ensemble ; les types personnalisés existants ne sont pas altérés.

#### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}`

Requiert `can_academic_year_read`. Une année absente, archivée ou hors périmètre renvoie `404`.

#### `PATCH /api/v1/establishments/{establishmentId}/school-years/{academicYearId}`

Requiert `can_academic_year_update`. Modifie partiellement le nom ou les dates; les nouvelles dates doivent encore contenir toutes les périodes actives.

#### `DELETE /api/v1/establishments/{establishmentId}/school-years/{academicYearId}`

Requiert `can_academic_year_delete`. Archive l’année sans supprimer ses données. Réponse `204 No Content`.

#### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/periods`

Requiert `can_academic_period_read`. Retourne les périodes actives triées par date de début.

#### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/periods`

Requiert `can_academic_period_create`.

```json
{
	"name": "Période 1",
	"startsOn": "2026-09-01",
	"endsOn": "2026-12-20"
}
```

Réponse `201 Created`. Dates hors année ou inversées : `400`; période chevauchante ou nom déjà pris dans l’année : `409`.

#### `PATCH /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/periods/{periodId}`

Requiert `can_academic_period_update`. Modifie partiellement le nom ou les dates; les règles de bornes et de chevauchement restent appliquées.

#### `DELETE /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/periods/{periodId}`

Requiert `can_academic_period_delete`. Archive la période sans supprimer l’historique. Réponse `204 No Content`.

## Catalogue scolaire

Les matières sont propres à un établissement et leur code est unique dans cet établissement. Une classe appartient directement à une année scolaire active; son code est unique dans l’année. Une matière peut être associée à plusieurs classes; une paire classe-matière ne peut être affectée qu’une seule fois. Les enseignants et emplois du temps ne font pas partie de ce lot.

### Matières

- `GET /api/v1/establishments/{establishmentId}/subjects` — permission `can_subject_read`; page des matières actives, filtrable par nom ou code (détail ci-dessous).
- `GET /api/v1/establishments/{establishmentId}/subjects/{subjectId}` — `can_subject_read`; fiche de la matière.
- `POST /api/v1/establishments/{establishmentId}/subjects` — `can_subject_create`; crée de 1 à 100 matières dans une seule transaction.
- `POST /api/v1/establishments/{establishmentId}/subjects/batch` — alias conservé, avec le même contrat et la même permission.
- `PATCH /api/v1/establishments/{establishmentId}/subjects/{subjectId}` — `can_subject_update`; modifie code ou nom.
- `DELETE /api/v1/establishments/{establishmentId}/subjects/{subjectId}` — `can_subject_delete`; archive, refus `409` si une classe active utilise la matière.

Pour la création, `establishmentId` est l’UUID de l’établissement dans le chemin ; aucun paramètre de requête n’est attendu. Le corps JSON contient obligatoirement `subjects`, une liste non nulle de 1 à 100 objets non nuls. Chaque objet contient `name` (obligatoire, non blanc, 100 caractères maximum) et éventuellement `code` (non blanc si fourni, 40 caractères maximum). Les espaces en début et fin sont retirés ; les codes sont normalisés en majuscules et doivent être uniques dans l’établissement et dans le lot. Plusieurs matières sans code sont autorisées.

```http
POST /api/v1/establishments/11111111-1111-1111-1111-111111111111/subjects
Authorization: Bearer <access_token>
Content-Type: application/json

{
  "subjects": [
    {"code": "MATH", "name": "Mathématiques"},
    {"name": "Français"}
  ]
}
```

Réponse `201 Created` : un tableau de matières dans l’ordre de la requête, chaque objet contenant `id`, `establishmentId`, `code` (nullable), `name`, `enabled`, `createdAt` et `updatedAt`. Exemple abrégé :

```json
[
  {"id": "22222222-2222-2222-2222-222222222222", "establishmentId": "11111111-1111-1111-1111-111111111111", "code": "MATH", "name": "Mathématiques", "enabled": true, "createdAt": "2026-10-21T10:00:00Z", "updatedAt": "2026-10-21T10:00:00Z"},
  {"id": "33333333-3333-3333-3333-333333333333", "establishmentId": "11111111-1111-1111-1111-111111111111", "code": null, "name": "Français", "enabled": true, "createdAt": "2026-10-21T10:00:00Z", "updatedAt": "2026-10-21T10:00:00Z"}
]
```

La création exige un JWT valide, `hasAuthority('can_subject_create')`, l’accès à l’établissement actif et la fonctionnalité `SCHOOL_MANAGEMENT` de sa licence. Les erreurs sont : `400 Bad Request` pour un UUID mal formé, un corps invalide, une liste absente/vide/trop longue ou une matière invalide ; `401 Unauthorized` pour une authentification absente ou invalide ; `403 Forbidden` pour une permission, un périmètre ou une fonctionnalité de licence refusés ; `404 Not Found` pour un établissement introuvable ou hors périmètre après les contrôles d’accès ; `409 Conflict` pour un code déjà utilisé, y compris dans le lot après normalisation. Toute erreur annule l’ensemble du lot, sans création partielle.

#### Lister les matières : pagination et recherche

`GET /api/v1/establishments/{establishmentId}/subjects?page=0&size=20&search=math`

| Paramètre | Défaut | Règles |
|---|---|---|
| `page` | `0` | Entier ≥ 0. |
| `size` | `20` | Entier de 1 à 100. |
| `search` | — | Facultatif, 100 caractères au plus après retrait des espaces de bord. Recherche le texte dans le nom **ou** le code, sans tenir compte de la casse. Les caractères `%` et `_` sont cherchés littéralement. Une valeur vide ou blanche ne filtre pas. |

Seules les matières actives sont renvoyées, triées par nom (espaces de bord ignorés), puis code, puis identifiant. La pagination est faite en base. Réponse `200 OK` avec l’enveloppe paginée commune, identique à `GET .../students` :

```json
{
  "content": [
    {"id": "<uuid>", "establishmentId": "<uuid>", "code": "MATH", "name": "Mathématiques",
     "enabled": true, "createdAt": "2026-09-01T08:00:00Z", "updatedAt": "2026-09-01T08:00:00Z"}
  ],
  "page": 0, "first": true, "last": true, "totalElements": 1, "totalPages": 1
}
```

Erreurs : `page` négatif, `size` hors de 1 à 100 ou `search` trop long : `400` avec un `ProblemDetail` ; JWT absent ou invalide : `401` ; permission, périmètre ou licence (`SCHOOL_MANAGEMENT`) manquant : `403` ; établissement absent, désactivé ou hors périmètre : `404`.

**Changement de contrat de `GET .../subjects`** (13 décembre 2026) : la réponse était un tableau de toutes les matières ; c’est désormais toujours une page, de 20 éléments par défaut. Un client qui affiche toutes les matières (listes déroulantes, par exemple) doit lire `content` et demander `size=100`, puis les pages suivantes tant que `last` vaut `false`.

**Changement de contrat de `POST .../subjects`** : l’ancien corps unitaire `{"code":"MATH","name":"Mathématiques"}` doit être enveloppé dans `{"subjects":[...]}`, même pour une seule matière. La réponse est désormais toujours un tableau. Les routes de lecture, modification et archivage restent inchangées.

### Classes

Une classe est un **niveau permanent de l’établissement** (« Sixième ») : elle ne dépend plus de l’année scolaire. C’est la **salle** (« Sixième A ») qui est annuelle et qui porte la capacité et les inscriptions. Son code est unique par établissement, et non plus par année.

**Changement de contrat** : ces routes étaient auparavant préfixées par `/school-years/{academicYearId}`, et la réponse contenait un champ `academicYearId`, désormais supprimé. Les ressources annuelles rattachées à une classe — salles, matières affectées, emplois du temps, contenus pédagogiques, listes d’élèves et présences — conservent le préfixe d’année.

- `GET /api/v1/establishments/{establishmentId}/classes` — permission `can_school_class_read`; liste les classes actives de l’établissement. Le paramètre de requête facultatif `academicYearId` (UUID) renseigne les indicateurs annuels `classroomCount` (salles actives), `totalCapacity` (somme de leurs capacités), `enrolledStudentCount` (élèves inscrits pour cette année) et `unassignedStudentCount` (inscrits actifs de la classe sans salle, en général après un import CSV ; voir [Rattacher des élèves inscrits à une salle](#rattacher-des-élèves-inscrits-à-une-salle)). Sans ce paramètre, ces quatre compteurs valent `0`, car ils n’ont pas de sens hors d’une année.
- `GET /api/v1/establishments/{establishmentId}/classes/{schoolClassId}` — `can_school_class_read`; fiche de classe, avec le même paramètre `academicYearId` facultatif.
- `GET /api/v1/establishments/{establishmentId}/classes/search` — `can_school_class_read` ; recherche paginée des classes actives : `search` (100 caractères au plus ; nom, code ou série), `series` (libellé exact), `academicYearId` (mêmes indicateurs que la liste), `page` (défaut 0) et `size` (défaut 10, de 1 à 100). Réponse paginée ; paramètre invalide : `400`.
- `GET /api/v1/establishments/{establishmentId}/classes/series` — `can_school_class_read` ; tableau des séries utilisées, pour le filtre précédent.
- `POST /api/v1/establishments/{establishmentId}/classes` — `can_school_class_create`; crée une classe sans salle. Réponse `201 Created` avec la classe. Un code déjà utilisé dans l’établissement renvoie `409`.
- `POST /api/v1/establishments/{establishmentId}/classes/bulk` — `can_school_class_create`; crée atomiquement 1 à 100 classes sans salle. Réponse `201 Created` avec le tableau des classes créées.
- `PATCH /api/v1/establishments/{establishmentId}/classes/{schoolClassId}` — `can_school_class_update`; modifie le code, le nom ou la série, indépendamment. Réponse `200 OK` avec la classe mise à jour, dont les compteurs annuels valent `0`.
- `DELETE /api/v1/establishments/{establishmentId}/classes/{schoolClassId}` — `can_school_class_delete`; archive la classe. Renvoie `409` tant que la classe a, dans une année active non terminée, une inscription, une salle ou un créneau actifs.

Les paramètres de chemin `establishmentId`, `academicYearId` et, pour une fiche, `schoolClassId` sont des UUID. L’année doit être active et appartenir au même établissement que la classe. Ces routes requièrent un JWT valide, la permission indiquée, l’accès à cet établissement et la fonctionnalité `SCHOOL_MANAGEMENT` active dans sa licence. L’administrateur d’établissement reste limité à son école.

À la création unitaire, `code` (1 à 40 caractères) et `name` (1 à 100 caractères) sont obligatoires et ne peuvent pas être blancs. Le code est normalisé en majuscules. `series` est un libellé libre facultatif de 100 caractères maximum, par exemple `Scientifique` ou `Littéraire` : aucune liste de séries n’est imposée. Plusieurs classes peuvent partager la même série ; elle ne change pas l’unicité du code dans l’année. Les espaces de début et de fin sont retirés ; une valeur omise, `null`, vide ou blanche crée une classe sans série. Aucun champ `classroom` ou `classrooms` ne fait partie du DTO de création de classe et aucune salle n’est créée automatiquement.

La création multiple utilise le même DTO et les mêmes validations pour chaque élément :

```json
{"classes":[{"code":"6A","name":"Sixième A","series":"Générale"},{"code":"6B","name":"Sixième B","series":"Générale"}]}
```

`classes` doit contenir de 1 à 100 objets valides. Les codes doivent être uniques dans la requête et dans l’année. Le traitement est atomique : si un élément échoue, aucune classe de la requête n’est conservée. Une erreur de validation identifie l’élément, par exemple `classes[1]: class code is duplicated in this request` (`400 Bad Request`) ; un code déjà présent en base ou une collision concurrente renvoie `409 Conflict` avec `classes[index]`. Aucun endpoint bulk ne crée de salle.

```json
{"code":"T-S-A","name":"Terminale A","series":"Scientifique"}
```

À la modification, chaque champ est facultatif : un champ omis ou `null` conserve sa valeur actuelle. Un code ou nom fourni doit rester non blanc. Pour changer uniquement la série :

```json
{"series":"Littéraire"}
```

Pour retirer la série, envoyer `{"series":""}` (une chaîne blanche a le même effet). Les anciennes requêtes contenant uniquement `code` et `name` restent acceptées et conservent la série existante lors d’un `PATCH`.

La création, la modification et la consultation d’une fiche renvoient `id`, `establishmentId`, `academicYearId`, `code`, `name`, `series`, `enabled`, `createdAt` et `updatedAt`. `series` vaut `null` si aucune série n’est définie, y compris pour les classes créées avant la migration V6. La liste renvoie un tableau de ces mêmes objets actifs, triés par nom ; la série figure également dans chaque entrée `establishment.classes` du dashboard.

Les deux créations et la salle sont des opérations indépendantes. Pour créer une salle, utiliser `POST .../classes/{schoolClassId}/classrooms`. Toutes les routes de création requièrent le JWT, `can_school_class_create` et le périmètre d’établissement actif vérifié par `@PreAuthorize`, sans exception de rôle administrateur. Erreurs de création/modification : corps, UUID ou valeur invalide (dont série dépassant 100 caractères) : `400 Bad Request` ; JWT absent, invalide ou expiré : `401 Unauthorized` ; permission ou périmètre insuffisant : `403 Forbidden` ; année, classe ou établissement absent, archivé ou hors périmètre : `404 Not Found` ; code déjà utilisé en création unitaire : `409 Conflict`. Les routes de consultation renvoient `200 OK`, ou `400`/`401`/`403`/`404` selon les mêmes règles de paramètres et d’accès.

### Salles ou groupes d’une classe

Une classe représente le niveau/groupe pédagogique parent (exemple : « Sixième », avec sa série éventuelle). Elle peut contenir plusieurs salles/groupes d’élèves (« Sixième A », « Sixième B »). Une salle appartient à une seule classe, une seule année et un seul établissement. La série et les matières restent définies sur la classe ; les frais et contenus ciblant cette classe concernent ses salles. Il ne s’agit pas d’une réservation de locaux physiques.

Une classe peut exister sans salle ; aucune salle `DEFAULT` ou salle principale n’est créée automatiquement. Les salles sont créées ou archivées indépendamment via les routes ci-dessous. Les opérations nécessitant une classe opérationnelle refusent une classe sans salle active avec `400 Bad Request` et le détail : « Cette opération est impossible : aucune salle de classe n'est associée à cette classe. Veuillez d'abord lui affecter au moins une salle. » Cela s’applique à la création manuelle ou au changement d’une inscription (pas à l’import CSV), à la consultation/enregistrement des présences de la classe, aux emplois du temps et à l’affectation d’enseignants à des salles. Le contenu pédagogique en ligne reste au niveau classe/matière et ne nécessite pas de salle. La simple création ou lecture d’une classe, l’affectation d’une matière sans enseignant, et les consultations guardian déjà autorisées ne nécessitent pas de salle.

Base des routes : `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms`. Tous les paramètres de chemin sont des UUID ; la classe et l’année doivent être actives et appartenir à l’établissement accessible au compte. JWT valide et fonctionnalité `SCHOOL_MANAGEMENT` active requis. L’administrateur d’établissement reste limité à son école. Les salles réutilisent les permissions des classes :

| Méthode et URL relative | Permission | Réponse et effet |
|---|---|---|
| `GET /classrooms` | `can_school_class_read` | `200` : tableau des salles actives, trié par nom puis identifiant. |
| `GET /classrooms/{classroomId}` | `can_school_class_read` | `200` : fiche de la salle active. |
| `POST /classrooms` | `can_school_class_create` | `201` : création avec `code`, `name` et `maxStudents` obligatoires. |
| `PATCH /classrooms/{classroomId}` | `can_school_class_update` | `200` : modification de `code`, `name` et/ou `maxStudents`. Champs omis ou `null` conservés. |
| `DELETE /classrooms/{classroomId}` | `can_school_class_delete` | `204` : archivage logique si aucune inscription ne référence la salle. |

Pour les URL relatives du tableau, le préfixe est celui de la classe (`.../classes/{schoolClassId}`). Le corps de création est par exemple :

```json
{"code":"B","name":"Sixième B","maxStudents":40}
```

`code` est non blanc, limité à 40 caractères, nettoyé et mis en majuscules ; il est unique dans la classe, y compris parmi les salles archivées. Le même code `A` est permis dans plusieurs classes distinctes. `name` est non blanc, limité à 100 caractères et nettoyé. `maxStudents` est un entier supérieur ou égal à 1. Un `PATCH` peut ne modifier que la capacité, par exemple `{"maxStudents":32}` ; elle ne peut pas être abaissée sous le nombre d’inscriptions déjà rattachées à la salle (`409`). Le parent de la salle n’est pas modifiable.

Les réponses de création, modification et consultation contiennent `id`, `establishmentId`, `academicYearId`, `schoolClassId`, `code`, `name`, `maxStudents`, `enabled`, `createdAt`, `updatedAt`, `occupiedSeats` et `remainingSeats`. La liste contient ces mêmes objets. `occupiedSeats` compte les inscriptions actives de la salle, calculées par le serveur avec la même règle que le contrôle de capacité ; `remainingSeats` vaut `max(0, maxStudents − occupiedSeats)`. La liste calcule l’occupation de toutes les salles en une seule agrégation : le client n’a plus à compter les inscriptions lui-même. Seule la prévisualisation de reprise d’année renvoie ces deux champs à `null`, l’occupation d’une salle source n’y étant pas calculée. Une salle ne peut être archivée si une inscription (même d’un élève archivé) ou un créneau actif la référence : `409`. Déplacer d’abord les élèves et archiver les créneaux concernés. Une salle pleine refuse toute nouvelle inscription et tout transfert entrant (`409`).

Erreurs : UUID/corps/code/nom/capacité invalide (capacité absente, non entière ou inférieure à 1) : `400` ; JWT absent, invalide ou expiré : `401` ; permission ou licence insuffisante : `403` ; établissement, année, classe ou salle absent, archivé ou hors périmètre : `404` ; code déjà utilisé dans la classe, capacité réduite sous l’effectif inscrit ou archivage d’une salle référencée : `409`. Les données d’une autre classe, année ou école ne peuvent pas être sélectionnées en modifiant les UUID.

**Campus d’une salle.** `campusId` est facultatif à la création et à la modification ; il désigne un campus actif de l’établissement (`404` sinon) et exige la fonctionnalité `MULTI_CAMPUS` (`403` sinon). Dans un `PATCH`, `campusId` omis ou `null` conserve la valeur et `clearCampus: true` retire le campus, même sans `MULTI_CAMPUS` ; fournir les deux renvoie `400`. Les réponses ajoutent `campusId` et `campusName`, `null` sans campus. La reprise d’année conserve le campus d’une salle s’il est encore actif, sinon la nouvelle salle n’en a pas.

## Campus

Base : `/api/v1/establishments/{establishmentId}/campuses`. Toutes les routes exigent l’accès à l’établissement et la fonctionnalité `MULTI_CAMPUS`, absente des offres existantes : la plateforme doit l’ajouter à une offre.

| Méthode et URL | Permission | Réponse et effet |
|---|---|---|
| `GET /campuses?includeArchived=false` | `can_campus_read` | `200` : tableau des campus. |
| `GET /campuses/summary?academicYearId={uuid}` | `can_campus_read` | `200` : `campusId`, `campusName`, `classroomCount`, `capacity`, `enrolledCount` par campus. |
| `POST /campuses` | `can_campus_create` | `201` : création. |
| `PATCH /campuses/{campusId}` | `can_campus_update` | `200` : modification d’un campus actif. |
| `DELETE /campuses/{campusId}` | `can_campus_delete` | `204` : archivage. |

```json
{"code":"NORD","name":"Campus Nord","address":"Rue 12","city":"Douala","phone":null}
```

`code` (40 caractères, mis en majuscules) et `name` (100) sont obligatoires à la création ; `address` (255), `city` (100) et `phone` (40) sont facultatifs. Dans un `PATCH`, un champ omis ou `null` est conservé et une chaîne vide efface un champ facultatif. Le code reste réservé après l’archivage. Un campus archivé ne peut pas être rouvert par l’API.

Dans le résumé, une ligne avec `campusId: null` regroupe les salles sans campus et les inscriptions sans salle ; un campus archivé reste visible s’il est utilisé dans l’année. `capacity` vaut `null` sans salle active.

Erreurs : `400` corps ou paramètre invalide ; `403` permission ou fonctionnalité ; `404` campus, année ou établissement absent ou hors périmètre ; `409` code déjà utilisé, ou archivage d’un campus dont une salle active appartient à une année ouverte.

### Affectations classe-matière

- `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/subjects` — permission `can_class_subject_read`.
- `PUT /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/subjects/{subjectId}` — `can_class_subject_assign`; affecte ou réactive l’association. Réponse `200 OK` avec l’affectation.
- `DELETE /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/subjects/{subjectId}` — `can_class_subject_unassign`; archive l’association. Renvoie `409` tant que des créneaux actifs utilisent cette matière dans la classe.

La classe et la matière doivent appartenir au même établissement. Réaffecter une paire déjà active renvoie `409`; une référence absente ou hors périmètre renvoie `404`.

## Reprise de salles depuis l’année précédente

Base : `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classrooms/rollover`.
`establishmentId` et `academicYearId` sont des UUID ; l’année dans l’URL est l’année **cible**, existante et active.

Les deux opérations requièrent un JWT avec `can_school_year_rollover`, attribuée par V10 à `ESTABLISHMENT_ADMIN` et délégable aux rôles de l’établissement. Le service revérifie le compte actif/non verrouillé, le rattachement à un employé actif du même établissement et la licence `SCHOOL_MANAGEMENT`. Un compte plateforme seul ou un parent seul n’a pas accès à cette opération. Les autorités sont relues en base à chaque requête.

### `GET .../classrooms/rollover`

Prépare la sélection sans modifier de données. Aucun paramètre de requête ni corps.
La source est l’année du même établissement dont la fin précède le début de la cible, avec la fin la plus récente (puis début, puis UUID en cas d’égalité). Elle peut être archivée. Une interruption entre deux années n’empêche donc pas la reprise de la dernière année disponible.

Réponse `200 OK` :

- `targetYear`, `sourceYear` : fiches d’années (`id`, `establishmentId`, `name`, `startsOn`, `endsOn`, `enabled`, dates d’audit). En l’absence d’année précédente, `sourceYear: null`, `classrooms: []`, `fees: []`.
- `classrooms` : objets `{classroom, schoolClass, subjects}`. Toutes les salles de la source, même archivées, sont proposées avec leur état ; la classe inclut son code, nom et sa série. `subjects` contient les matières encore actives et affectées activement à cette classe. Les matières sont définies au niveau de la classe, partagées entre ses salles.
- `financeAvailable` : accès à `TUITION` par licence active ; si faux, les trois listes financières sont vides.
- `fees` : définitions actives de frais annuels ou affectés aux classes de la source (format `TuitionFeeResponse` : identifiant, type, nom, montant, devise, échéance, portée et `schoolClassIds`). Les frais individuels sont exclus.
- `feeTypes`, `paymentMethods` : types et moyens de paiement actifs de l’établissement, au format des endpoints existants. Leur configuration est commune aux années ; elle est réutilisée sans duplication.

### `POST .../classrooms/rollover`

Reprend une ou plusieurs salles en une transaction. Réponse `200 OK`, y compris si les ressources ont déjà été reprises.

```json
{
  "sourceAcademicYearId": "11111111-1111-4111-8111-111111111111",
  "classroomIds": ["22222222-2222-4222-8222-222222222222", "33333333-3333-4333-8333-333333333333"],
  "includeAnnualFees": true,
  "feeOverrides": {
    "44444444-4444-4444-8444-444444444444": {
      "dueDate": "2027-10-15",
      "feeTypeId": "55555555-5555-4555-8555-555555555555"
    }
  }
}
```

- `sourceAcademicYearId` obligatoire : l’année source proposée par le GET. Une autre année est refusée.
- `classroomIds` obligatoire : 1 à 200 UUID distincts de salles de cette source et de cet établissement. Aucune salle supplémentaire n’est créée implicitement, notamment aucune salle `DEFAULT`.
- `includeAnnualFees` facultatif, défaut `true` (également pour `null`) : inclut les frais applicables à toute l’année. À `false`, seuls les frais des classes sélectionnées sont repris. Un frais annuel conserve sa portée annuelle, même si une seule salle est sélectionnée.
- `feeOverrides` facultatif : au plus 200 entrées, indexées par UUID de frais source effectivement retenus. Chaque objet accepte `dueDate` et/ou `feeTypeId`, tous deux facultatifs. Une entrée vide conserve les valeurs par défaut. Un UUID inconnu ou un frais exclu de la sélection donne `400`.

Règles de reprise :

1. Copier les classes parentes une seule fois (`code`, `name`, `series`), puis les salles sélectionnées (`code`, `name`) en état actif. Les sources archivées sont conservées et peuvent être reprises.
2. Réutiliser les matières actives et recopier leurs affectations à la classe cible ; réactiver une affectation cible désactivée. Une matière source devenue inactive/absente est ignorée et signalée par `skippedSubjectIds`. Une classe sans matière est acceptée.
3. Copier les définitions de frais actives, leurs types, montants, devises et échéances, pour les seules classes reprises. Un frais multiclasse est créé une fois ; les lots suivants ajoutent les classes nouvellement reprises à cette même définition. Les types et modes de paiement sont communs à l’établissement : leurs identifiants et paramètres existants sont conservés. Un type archivé n’est pas réactivé : fournir un `feeTypeId` actif de la même école. Pour un ancien frais sans identifiant de type, un type actif de même code est réutilisé, sinon un remplacement explicite est nécessaire.
4. Décaler l’échéance du nombre d’années civiles séparant les débuts des deux années scolaires (29 février vers 28 février si nécessaire). L’échéance doit appartenir à la cible ; utiliser `feeOverrides.dueDate` si les calendriers diffèrent.
5. Réutiliser les ressources déjà liées par une reprise antérieure. Sans lien, une classe de même code est réutilisée si son nom et sa série correspondent ; une salle de même code dans la classe doit avoir le même nom. Une ressource cible archivée ou incompatible donne `409`. Les modifications ultérieures de code/nom/série d’une classe ou salle déjà liée sont conservées.
6. Un frais cible de même nom n’est réutilisé que si son montant, devise, échéance, type et portée (annuelle ou classes, sans élève individuel) correspondent. Seules les classes du périmètre peuvent être ajoutées. Aucun montant ou paramètre existant n’est écrasé. Une divergence, y compris sur un frais déjà lié, donne `409`.
7. **Seul le paramétrage financier est repris.** Aucun élève, inscription, charge/créance, impayé, paiement, reçu ou séquence de reçus n’est copié ni modifié. Aucune facturation automatique des élèves déjà inscrits dans la cible : l’application ultérieure relève de `POST .../tuition-fees/{feeId}/apply`. Les frais copiés s’appliqueront normalement aux futures inscriptions, avec règlement complet ou avance explicitement acceptée. Les emplois du temps et contenus pédagogiques ne sont pas repris par cette opération.
8. Les années sont verrouillées pour sérialiser les reprises concurrentes et éviter les doublons. Toute erreur annule les créations, extensions, affectations et liens de la demande entière. La provenance et l’auteur sont conservés en base ; les sources restent inchangées.

Exemple de réponse :

```json
{
  "sourceAcademicYearId": "11111111-1111-4111-8111-111111111111",
  "targetAcademicYearId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "classes": [],
  "classrooms": [{"sourceId": "22222222-2222-4222-8222-222222222222", "targetId": "88888888-8888-4888-8888-888888888888", "created": true}],
  "subjectAssignmentsCreated": 0,
  "skippedSubjectIds": [],
  "fees": [{"sourceId": "44444444-4444-4444-8444-444444444444", "targetId": "99999999-9999-4999-8999-999999999999", "created": true}],
  "createdBy": "administrateur@example.org"
}
```

`created: false` indique une ressource réutilisée ; un frais réutilisé peut avoir reçu de nouvelles classes. `classes` est désormais toujours vide et `subjectAssignmentsCreated` toujours `0` : une classe est permanente et ses matières la suivent, il n’y a donc plus ni classe ni affectation à recopier d’une année sur l’autre. La reprise ne porte plus que sur les salles et la configuration financière. Ces deux champs sont conservés pour ne pas rompre les clients existants. La réponse ci-dessus illustre une seule salle ; chaque salle demandée a son entrée dans `classrooms`.

Erreurs : `400` pour corps/UUID invalides, liste vide/doublonnée, mauvaise année source, type ou échéance invalides ; `401` sans JWT valide ; `403` sans permission/compte/licence requis (`TUITION` aussi si des frais sont à reprendre) ; `404` pour établissement/année cible hors périmètre ou inactif, salle hors source, ou absence de précédente au POST ; `409` pour collision incompatible, cible archivée ou conflit d’intégrité. Les erreurs métier renvoient `application/problem+json` avec un détail et aucune écriture partielle.

## Emplois du temps par salle

Les emplois du temps sont définis pour une salle/groupe d’élèves (`classroomId`, par exemple « Sixième A ») d’une classe et d’une année. Deux groupes d’une même classe peuvent avoir des cours simultanés avec des ressources différentes. Le champ facultatif `roomCode` identifie séparément un local physique partagé, par exemple `LAB-A`.

Base des routes par salle, notée `B` ci-dessous : `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/timetable`.

Tous les identifiants de chemin sont des UUID. Le compte authentifié doit être actif, non verrouillé, rattaché à un membre du personnel actif de cette école ou habilité plateforme, avec la permission de l’action. Le lien au compte, les rôles actifs et les permissions actuelles sont revérifiés en base ; un JWT contenant une ancienne permission ne suffit pas après révocation. La fonctionnalité `SCHOOL_MANAGEMENT` doit être active. L’école, l’année, la classe et la salle doivent être actives et cohérentes. Aucun accès parent n’est ajouté. Le rôle plateforme `ADMIN` n’obtient pas ces permissions par défaut.

La migration V9 attribue `can_timetable_read`, `can_timetable_create`, `can_timetable_update`, `can_timetable_delete` et `can_timetable_copy` à `ESTABLISHMENT_ADMIN`. Ces droits sont assignables via les rôles locaux. Les autorités sont résolues en base à chaque requête.

| Méthode et URL | Permission | Réponse |
|---|---|---|
| `GET B` | `can_timetable_read` | `200` : créneaux récurrents actifs ; filtre facultatif `dayOfWeek`. |
| `GET B/{entryId}` | `can_timetable_read` | `200` : fiche d’un créneau actif de cette salle. |
| `POST B` | `can_timetable_create` | `201` : créneau créé. |
| `PUT B/{entryId}` | `can_timetable_update` | `200` : remplacement complet des paramètres du créneau. |
| `DELETE B/{entryId}` | `can_timetable_delete` | `204` : archivage logique du créneau. |
| `GET B/day?date=YYYY-MM-DD` | `can_timetable_read` | `200` : occurrences de la journée. |
| `GET B/week?date=YYYY-MM-DD` | `can_timetable_read` | `200` : semaine contenant la date, du lundi au dimanche. |
| `POST B/copy` | `can_timetable_copy` | `201` : liste des nouveaux créneaux de la salle cible. `can_timetable_delete` est aussi requis pour remplacer la destination. |

### Création et modification d’un créneau

Le `POST` et le `PUT` prennent le même corps :

```json
{
  "subjectId":"<uuid-matiere>",
  "teacherId":"<uuid-membre-personnel>",
  "dayOfWeek":"MONDAY",
  "startTime":"08:00",
  "endTime":"09:00",
  "validFrom":"2026-09-01",
  "validUntil":"2027-06-30",
  "roomCode":"LAB-A"
}
```

- `subjectId`, `dayOfWeek`, `startTime`, `endTime` sont obligatoires. La matière doit être active et affectée à la classe parente de la salle.
- `teacherId` est facultatif ; `null` signifie enseignant à affecter. Une valeur renseignée doit désigner un membre du personnel actif de la même école ; aucun rôle métier « enseignant » n’est imposé dans le modèle actuel du personnel.
- `dayOfWeek` vaut `MONDAY`, `TUESDAY`, `WEDNESDAY`, `THURSDAY`, `FRIDAY`, `SATURDAY` ou `SUNDAY`. Le filtre de liste utilise les mêmes valeurs.
- Les heures sont locales à l’école, sans conversion UTC, en minutes entières (`HH:mm` ou `HH:mm:00`). La fin doit être strictement après le début dans la même journée ; pas de créneau passant minuit ni de `24:00`.
- `validFrom` et `validUntil` sont des dates inclusives dans l’année. Une valeur omise ou `null` prend respectivement le début et la fin de l’année. La période doit contenir au moins une occurrence du jour choisi.
- `roomCode` est facultatif, limité à 40 caractères, nettoyé et normalisé en majuscules ; vide/blanc devient `null`. Il s’agit d’un libellé de local physique, sans catalogue supplémentaire.

Le `PUT` remplace l’ensemble de ces paramètres : omettre `teacherId` ou `roomCode` les remet à `null`, et omettre les dates rétablit les bornes de l’année. L’identifiant, la salle, la classe, l’année, l’auteur/date de création et la provenance de copie sont conservés. Le déplacement d’un créneau vers une autre salle passe par une copie puis l’archivage de l’ancien.

Les réponses de fiche/création/modification et les entrées des listes contiennent : `id`, `establishmentId`, `academicYearId`, `schoolClassId`, `classroomId`, `subjectId`, `teacherId`, `dayOfWeek`, `startTime`, `endTime`, `validFrom`, `validUntil`, `roomCode`, `enabled`, `copiedFromId`, `createdBy`, `updatedBy`, `createdAt`, `updatedAt`. Les heures sont renvoyées au format `HH:mm:ss`. `copiedFromId` est `null` pour une création directe et référence le créneau d’origine pour une copie. Les listes sont triées par jour, heure de début puis identifiant. L’archivage conserve les données et l’auteur de l’opération ; le créneau disparaît des lectures actives.

### Conflits de planning

Deux créneaux actifs sont incompatibles s’ils partagent un jour de semaine, une occurrence dans leurs périodes inclusives et des heures qui se recouvrent, avec au moins une ressource commune : salle/groupe, enseignant renseigné ou `roomCode` renseigné. Un cours de 08:00 à 09:00 peut être suivi d’un autre à 09:00. Les contrôles portent sur toutes les années actives de l’école lorsque leurs dates se recouvrent ; une année différente ne rend pas l’enseignant disponible automatiquement.

Les jours non ouvrés retirent les occurrences des vues datées mais ne libèrent pas les réservations du modèle : retirer ensuite un jour férié ne doit pas créer de double réservation. Les écritures des emplois du temps d’une école sont sérialisées pour éviter deux réservations concurrentes, y compris lorsque les salles n’ont encore aucun créneau.

### Vues journalière et hebdomadaire

`date` est obligatoire et doit appartenir à l’année. Une journée renvoie :

```json
{"date":"2026-09-07","withinAcademicYear":true,"nonWorkingDay":null,"entries":[]}
```

`entries` contient les créneaux de ce jour dans leur période de validité. Pour un jour non ouvré configuré, le tableau est vide et `nonWorkingDay` contient son libellé. Aucun week-end n’est fermé implicitement.

La vue semaine renvoie `startsOn` (lundi), `endsOn` (dimanche) et `days` (sept objets de journée). Aux bords de l’année, les jours hors année ont `withinAcademicYear: false` et aucune entrée. Le modèle renvoyé par `GET B` reste consultable intégralement, sans filtrage des vacances.

### Duplication vers une autre salle

`POST B/copy` prend par exemple :

```json
{
  "targetClassroomId":"<uuid-salle-destination>",
  "replaceExisting":false,
  "copyTeachers":false,
  "copyRoomCodes":false,
  "teacherMappings":{"<uuid-enseignant-source>":"<uuid-enseignant-destination>"}
}
```

`targetClassroomId` est obligatoire. La cible doit être différente de la source, active et dans la même école et année. Elle peut appartenir à une autre classe si toutes les matières copiées y sont déjà affectées et actives. Une source vide est refusée.

Les trois options booléennes sont facultatives, avec `false` par défaut (également pour `null`) :

- `replaceExisting: false` ajoute les créneaux à la cible en conservant ses créneaux actuels. Avec `true`, **tous les créneaux actifs de la cible sont archivés**, puis remplacés par la copie ; il faut aussi `can_timetable_delete` dans le jeton et en base.
- `copyTeachers: false` laisse les enseignants non affectés, sauf ceux indiqués par `teacherMappings`. Avec `true`, les enseignants source sont conservés en l’absence de remplacement explicite. Conserver un enseignant déjà réservé aux mêmes heures par la source provoque `409`.
- `copyRoomCodes: false` laisse les locaux physiques non affectés. Avec `true`, leurs codes sont conservés et restent soumis au contrôle de conflit, y compris avec la source.

`teacherMappings` est un objet facultatif de zéro à 100 paires UUID source → UUID destination, sans valeurs nulles. Chaque source doit être un enseignant présent dans le planning source ; les enseignants destination doivent être actifs dans cette école. Le mapping prime sur `copyTeachers`.

`validFrom` et `validUntil` peuvent être fournis pour redéfinir la période de toutes les copies ; sinon chaque créneau conserve ses dates source. Les nouvelles périodes doivent rester dans l’année et contenir une occurrence de leur jour.

Tous les créneaux candidats et leurs références sont validés avant le remplacement. Le contrôle inclut les conflits avec la source, la cible conservée, les autres salles et les autres copies. Un échec ne modifie ni source ni destination. Réponse `201 Created` : tableau des nouveaux créneaux avec de nouveaux UUID, leur `copiedFromId` et le compte authentifié comme auteur. La source reste intacte. Répéter une copie aux mêmes horaires est normalement refusé par les conflits ; aucun doublon n’est silencieusement ignoré.

### Jours non ouvrés de l’année

Base : `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/timetable/non-working-days`.

- `GET` requiert `can_timetable_read` et renvoie `200` avec les objets `{date,name}` triés par date.
- `PUT` requiert `can_timetable_update` et remplace toute la liste pour cette année dans l’école. Corps : `{"days":[{"date":"2026-12-25","name":"Jour férié"}]}`. La liste est obligatoire, de zéro à 730 entrées non nulles, avec des dates uniques dans l’année et des noms non blancs de 100 caractères maximum. `{"days":[]}` efface la liste. Réponse `200` avec la liste normalisée. Un corps invalide laisse la liste précédente intacte.

Ces jours s’appliquent à toutes les salles de cette année et seulement aux vues datées des emplois du temps ; les règles du module de présence restent distinctes.

### Erreurs et sécurité

- `400 Bad Request` : UUID, corps, jour, heure, date, filtre ou mapping invalide ; période sans occurrence ; source vide ou identique à la cible ; calendrier incohérent.
- `401 Unauthorized` : JWT absent, invalide ou expiré.
- `403 Forbidden` : permission insuffisante (y compris remplacement sans droit de suppression), compte/employé inactif ou non lié, permission révoquée, ou licence `SCHOOL_MANAGEMENT` absente.
- `404 Not Found` : école, année, classe, salle, matière affectée, enseignant ou créneau absent, archivé ou hors périmètre ; cible d’une autre école/année.
- `409 Conflict` : chevauchement ou conflit d’intégrité. Le conflit métier renvoie un `ProblemDetail` avec `conflictingEntryId`, identifiant du premier créneau incompatible dans cette école. Aucun détail SQL n’est exposé.

Les clés étrangères vérifient aussi en base le périmètre de la salle, de la matière affectée, de l’enseignant et de la provenance de copie. Les créneaux des classes, salles ou années archivées restent conservés mais sont exclus des lectures et réservations actives.

## Inscriptions

Les nouvelles inscriptions exposent un `createdAt` en UTC à la microseconde. La date retournée à la création est identique à celle relue en base et reste inchangée lors d’un changement de salle.

Une inscription rattache un élève actif à une classe et à une seule salle pour une année scolaire active. Les frais actifs applicables à l’élève deviennent dus à l’inscription, sans encaissement. L’élève, l’année, la classe et la salle doivent appartenir au même établissement ; la salle doit appartenir à cette classe et à cette année. Un élève ne peut avoir qu’une inscription par année (`409` en cas de doublon), même si une autre salle est choisie. Seule la salle peut être modifiée dans la même classe via le `PATCH` ci-dessous ; l’inscription n’est pas supprimable. Les années suivantes créent de nouveaux enregistrements et préservent l’historique.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollments`

Requiert `can_enrollment_read`. Retourne les inscriptions de l’année, triées par date de création, avec leur `classroomId` unique, `null` pour un élève importé qui n’a pas encore de salle. Réponse `200 OK` : tableau d’objets `id`, `establishmentId`, `studentId`, `academicYearId`, `schoolClassId`, `classroomId`, `advanceAccepted`, `paymentDecisionBy`, `createdAt`, `status`, `cancelledAt`, `cancelledBy`, `cancellationReason`, `paymentStatus`. Une année peut contenir plusieurs lignes pour un élève réinscrit : une seule `ACTIVE`, les autres `CANCELLED`. `paymentStatus` vaut `NO_FEES`, `PAID`, `PARTIALLY_PAID` ou `UNPAID` ; il est `null` sans `can_tuition_read`, sans la fonctionnalité `TUITION` et pour une inscription annulée. `advanceAccepted` conserve l’autorisation donnée à la création ; il n’est pas recalculé lorsque le solde est réglé plus tard. Pour une inscription antérieure à V8, ce drapeau vaut `false` et l’auteur vaut `null`, sans attester d’un règlement intégral historique.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollments`

Requiert `can_enrollment_create`, et `can_payment_schedule_override` si une sélection financière contient une remise, l’approbation d’un report ou une dérogation au minimum. Les fonctionnalités `STUDENT_RECORDS` et `SCHOOL_MANAGEMENT` doivent être actives ; `TUITION` est aussi exigée si des frais actifs s’appliquent. Le compte reste limité à son établissement.

```json
{
	"studentId": "<uuid-eleve>",
	"schoolClassId": "<uuid-classe>",
	"classroomId": "<uuid-salle>",
	"financialSelections": [{"feeId":"<uuid-frais>","paymentPlanId":"<uuid-modele>"}]
}
```

`schoolClassId` est obligatoire, ainsi que **soit** `studentId`, **soit** `newStudent` (les deux ou aucun : `400`). `newStudent` reprend le corps de `POST .../students` et exige aussi `can_student_create` : l’élève est créé dans la même transaction que son affectation, si bien qu’aucun dossier n’est conservé si l’inscription est refusée. Son identifiant est renvoyé dans `studentId`. Un matricule national déjà attribué renvoie `409` avec `code: "NATIONAL_STUDENT_NUMBER_TAKEN"`.

```json
{"newStudent": {"firstName": "Awa", "lastName": "Ngo", "dateOfBirth": "2014-03-08"}, "schoolClassId": "<uuid-classe>", "classroomId": "<uuid-salle>"}
```

`classroomId` peut être omis ou `null` uniquement si la classe possède exactement une salle active : celle-ci est alors sélectionnée. Avec plusieurs salles actives, le choix explicite est obligatoire (`400` sinon) ; sans salle active, l’inscription est refusée (`400`). Une salle inactive ou d’une autre classe, année ou école renvoie `404`.

**Aucun paiement n’est accepté** : un tableau `payments` non vide renvoie `400` avec `code: "ENROLLMENT_PAYMENT_NOT_ALLOWED"` et rien n’est enregistré. Les frais dus se règlent ensuite par `POST .../fee-collections`. `financialSelections` est facultatif (100 entrées au plus) ; voir l’aperçu `enrollment-finance/preview`.

Les frais applicables sont les définitions actives du même établissement et de la même année, de portée annuelle, de portée classe (y compris les sélections multiples contenant la classe choisie) ou visant cet élève. Les frais d’une autre classe, année ou personne et les définitions désactivées sont exclus. Une échéance future n’exclut pas un frais. Des créances déjà payées pour ces mêmes frais/élève/année sont réutilisées sans nouvel encaissement ni doublon.

La transaction crée l’inscription et génère ou réutilise ses créances ; un refus annule l’ensemble. Les créations de frais et d’inscriptions d’une même année sont sérialisées afin de vérifier une grille cohérente. Les créances apparaissent aussitôt dans la liste des soldes impayés ; un élève sans inscription confirmée n’y figure que pour ses créances déjà ouvertes (`POST .../fee-collections/charges`).

Réponse `201 Created` : `id`, `establishmentId`, `studentId`, `academicYearId`, `schoolClassId`, `classroomId`, `advanceAccepted`, `paymentDecisionBy`, `createdAt`, `status`. Elle ne contient aucun paiement.

Erreurs : corps ou UUID invalide, paiement joint, modalité incohérente ou report à approuver : `400` ; JWT absent/invalide/expiré : `401` ; permission, licence ou périmètre du compte insuffisant : `403` ; élève, année, classe, salle ou frais absent, archivé ou hors périmètre : `404` ; inscription déjà existante, salle à sa capacité maximale ou conflit avec un échéancier existant : `409`. Un dossier `TRANSFERRED` ou `LEFT` renvoie `409` avec `code: "STUDENT_REINTEGRATION_REQUIRED"` : le remettre d’abord en `PRE_REGISTERED`.

La migration V8 préserve les inscriptions et paiements antérieurs, sans inventer de règlement ni d’auteur. Les nouveaux frais créés après une inscription restent des créances à régler ; ils n’annulent pas rétroactivement l’inscription existante. Un changement de salle ne modifie aucune créance.

### `PATCH /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollments/{enrollmentId}`

Requiert `can_enrollment_update`, attribuée par la migration V7 à `ESTABLISHMENT_ADMIN` et assignable via les rôles locaux. Les autorités sont résolues en base à chaque requête. Les identifiants de chemin sont des UUID ; l’inscription doit appartenir à l’année et à l’établissement accessibles au compte.

```json
{"classroomId":"<uuid-nouvelle-salle>"}
```

La salle cible doit disposer d’une place libre ; un transfert vers une salle pleine renvoie `409 Conflict`.

`classroomId` est obligatoire, non nul et doit désigner une salle active de la même classe. L’élève, la classe et l’année doivent rester actifs. La réponse `200 OK` contient l’inscription avec sa nouvelle salle ; son `id`, sa date de création, son élève, sa classe et son année restent les mêmes. Les présences restent liées à cette inscription et aucun frais n’est réappliqué. Réaffecter la salle actuelle est permis. La distribution par salle reflète l’affectation actuelle ; aucun historique séparé des changements de salle n’est exposé.

Erreurs : corps/UUID invalide ou `classroomId` absent/null : `400` ; JWT absent/invalide/expiré : `401` ; permission ou licence insuffisante : `403` ; inscription, élève, année, classe ou salle absent, archivé ou hors périmètre (y compris une salle d’une autre classe) : `404` ; salle cible pleine : `409`.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/students`

Requiert `can_enrollment_read`. Retourne les élèves actifs inscrits dans cette classe pour l’année indiquée. Le paramètre de requête facultatif `classroomId` (UUID) limite le résultat aux élèves de cette salle ; sans filtre, toutes les salles de la classe sont incluses. Exemple : `GET .../classes/{schoolClassId}/students?classroomId={uuid-salle}`. Réponse `200 OK` : tableau de `id`, `studentNumber`, `firstName`, `lastName`. Une classe ou salle absente, archivée ou hors périmètre renvoie `404` ; filtre UUID invalide : `400` ; JWT absent/invalide : `401` ; permission ou licence insuffisante : `403`.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/students/search`

Requiert `can_enrollment_read`. Recherche paginée des élèves inscrits dans la classe : `search` (100 caractères au plus ; nom, prénom ou matricule), `classroomId` (élèves de cette salle), `withoutClassroom` (`true` : seulement les élèves sans salle), `page` (défaut 0) et `size` (défaut 10, de 1 à 100). Réponse paginée des mêmes objets que la liste ci-dessus, avec en plus `classroomId` et `classroomName`, `null` pour un élève sans salle ; mêmes erreurs, et `400` pour un paramètre invalide.

## Rattacher des élèves inscrits à une salle

Ces deux routes placent dans une salle des élèves **déjà inscrits** dans la classe pour l’année : élèves importés sans salle (`classroomId: null`) ou élèves à déplacer depuis une autre salle de la même classe. Elles ne créent **aucune** inscription, créance ni paiement ; l’inscription reste `POST .../enrollments`. Le changement de classe n’est pas pris en charge. Conception détaillée : [docs/affectation-eleves-salle.md](docs/affectation-eleves-salle.md) ; contrat client : [docs/contrat-api-rattachement-salle.md](docs/contrat-api-rattachement-salle.md).

**Règle financière.** Un élève ne peut être rattaché que si aucune créance active d’un type de frais marqué bloquant dans l’[ordre de paiement](#ordre-facultatif-de-paiement-des-types-de-frais-v24) ne reste due : tout le restant dû en mode `FULL_PAYMENT`, les seules échéances exigibles en mode `DUE_INSTALLMENTS`. Contrairement à l’encaissement, aucun type cible n’est en jeu : **tous** les types bloquants comptent, et `priority` vaut la valeur sentinelle `2147483647`. Seules les créances existantes sont évaluées. La règle ne s’applique pas si l’ordre de paiement est désactivé (défaut) ou si l’établissement n’a pas la fonctionnalité `TUITION`.

Ces routes exigent un JWT valide, l’accès à l’établissement et les fonctionnalités `STUDENT_RECORDS` et `SCHOOL_MANAGEMENT`. Les autorités sont relues en base à chaque requête.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classroom-assignment-candidates`

Requiert `can_enrollment_read`. Liste les candidats au rattachement et indique pour chacun s’il peut être rattaché.

| Paramètre | Défaut | Règles |
|---|---|---|
| `search` | — | Facultatif, 100 caractères au plus après nettoyage. Nom complet dans les deux ordres ou numéro, insensible à la casse et aux accents ; les caractères `%` et `_` sont cherchés littéralement. |
| `withoutClassroomOnly` | `false` | `true` : seulement les inscrits sans salle. |
| `studentId` | — | UUID répété de 1 à 100 fois. Change le mode de lecture (voir ci-dessous). |
| `page` | `0` | Entier ≥ 0. |
| `size` | `20` | Entier de 1 à 100. |

- **Sans `studentId`** (fiche de la classe) : inscriptions **actives** de la classe pour l’année dont l’élève est actif, paginées en base, triées par nom, prénom, numéro. `search` et `withoutClassroomOnly` s’appliquent.
- **Avec `studentId`** (sélection depuis la liste des élèves) : exactement ces élèves (doublons ignorés), quelle que soit leur situation, pour expliquer ceux qui ne peuvent pas être rattachés. `search` et `withoutClassroomOnly` sont ignorés ; `page` et `size` découpent la liste triée. Un élève absent, archivé ou d’un autre établissement renvoie `404`.

Réponse `200 OK`, enveloppe paginée (`content`, `page`, `first`, `last`, `totalElements`, `totalPages`) :

```json
{
  "content": [{
    "studentId": "11111111-1111-4111-8111-111111111111",
    "studentNumber": "STU-00000001",
    "firstName": "Ada",
    "lastName": "Lovelace",
    "enrollmentId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
    "enrolledSchoolClassId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
    "enrolledClassName": "Sixième",
    "currentClassroomId": null,
    "currentClassroomName": null,
    "eligible": true,
    "ineligibilityCode": null,
    "paymentEligibility": {"enabled": true, "mode": "FULL_PAYMENT", "priority": 2147483647, "blocked": false, "blockingFees": []}
  }],
  "page": 0, "first": true, "last": true, "totalElements": 1, "totalPages": 1
}
```

Les champs d’inscription (`enrollmentId`, `enrolledSchoolClassId`, `enrolledClassName`, `currentClassroomId`, `currentClassroomName`) sont `null` sans inscription active ; `currentClassroom*` est `null` pour un inscrit sans salle.

| `ineligibilityCode` | Situation |
|---|---|
| `null` (`eligible: true`) | inscription active dans cette classe |
| `BLOCKING_FEE_UNPAID` | un frais bloquant reste dû |
| `NOT_ENROLLED_IN_CLASS` | aucune inscription active cette année (une inscription annulée compte comme absente) |
| `ENROLLED_IN_OTHER_CLASS` | inscription active dans une autre classe |

La lecture ne connaît pas la salle visée : le client désactive aussi un élève dont `currentClassroomId` est la salle choisie. `paymentEligibility` a la forme déjà renvoyée par les créances (`blockingFees[]` : `chargeId`, `feeId`, `feeTypeId`, `name`, `priority`, `remainingDue`, `remainingTotal`, `currency`). Il n’est renseigné qu’avec `can_tuition_read`, pour les élèves inscrits dans la classe et si l’établissement a `TUITION` ; sinon il vaut `null`. `eligible` et `BLOCKING_FEE_UNPAID` sont calculés dans tous les cas.

Erreurs : paramètre invalide (`page`, `size`, `search` trop long, plus de 100 `studentId`, UUID mal formé) : `400` ; JWT absent ou invalide : `401` ; permission ou licence manquante : `403` ; année, classe ou élève demandé absent, archivé ou hors périmètre : `404`.

### `PUT /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/students`

Requiert `can_enrollment_update`, la même permission que le `PATCH` d’une inscription. Rattache le lot à la salle.

```json
{"studentIds": ["11111111-1111-4111-8111-111111111111", "22222222-2222-4222-8222-222222222222"]}
```

`studentIds` est obligatoire et contient de 1 à 100 UUID non nuls et distincts. Pour chaque élève, l’inscription active change de salle ; son identifiant, sa date de création, ses présences et ses frais sont conservés, et aucun frais n’est réappliqué. Un élève déjà dans la salle revient avec `status: "UNCHANGED"` : il ne consomme pas de place et la règle financière ne s’applique pas à lui. Le lot ajoute à la salle sans en retirer personne ; rejouer la même requête donne le même état (les élèves reviennent alors en `UNCHANGED`). Aucun en-tête `Idempotency-Key` n’est attendu.

Le traitement est **tout ou rien** : un refus annule tous les changements de salle du lot. Le lot verrouille la classe, comme une inscription ou un `PATCH` de salle, puis les inscriptions visées dans l’ordre de leurs identifiants ; la capacité est contrôlée sous ce verrou.

Réponse `200 OK` :

```json
{
  "schoolClassId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
  "classroomId": "dddddddd-dddd-4ddd-8ddd-dddddddddddd",
  "assignedCount": 2,
  "unchangedCount": 1,
  "occupiedSeats": 24,
  "remainingSeats": 6,
  "assignments": [
    {"studentId": "11111111-1111-4111-8111-111111111111", "enrollmentId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", "previousClassroomId": null, "status": "ASSIGNED"},
    {"studentId": "22222222-2222-4222-8222-222222222222", "enrollmentId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "previousClassroomId": "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee", "status": "ASSIGNED"},
    {"studentId": "33333333-3333-4333-8333-333333333333", "enrollmentId": "ffffffff-ffff-4fff-8fff-ffffffffffff", "previousClassroomId": "dddddddd-dddd-4ddd-8ddd-dddddddddddd", "status": "UNCHANGED"}
  ]
}
```

`assignments` suit l’ordre de `studentIds`. `occupiedSeats` et `remainingSeats` décrivent la salle après le rattachement.

Erreurs ; les conflits métier sont des `ProblemDetail` avec `code` :

| Statut | `code` | Cause | Propriétés |
|---|---|---|---|
| `400` | — | corps invalide, liste vide ou de plus de 100 éléments, UUID nul ou en double | — |
| `401` | — | JWT absent, invalide ou expiré | — |
| `403` | — | permission, périmètre ou licence manquante | — |
| `404` | — | année, classe, salle ou élève absent, archivé ou hors périmètre ; salle désactivée, d’une autre classe ou d’une autre année | — |
| `409` | `NOT_ENROLLED_IN_CLASS` | au moins un élève n’a pas d’inscription active cette année | `studentIds` |
| `409` | `ENROLLED_IN_OTHER_CLASS` | au moins un élève est inscrit dans une autre classe | `studentIds` |
| `409` | `ASSIGNMENT_BLOCKING_FEE_UNPAID` | au moins un élève doit un frais bloquant | `students: [{studentId, blockingFees}]` ; `blockingFees` vaut `null` sans `can_tuition_read` |
| `409` | `CLASSROOM_CAPACITY_EXCEEDED` | moins de places libres que d’élèves entrants | `remainingSeats`, `requestedCount` |

Les refus sont évalués dans l’ordre du tableau ; seul le premier est renvoyé. Exemple :

```json
{"type": "about:blank", "title": "Conflict", "status": 409, "detail": "The classroom does not have enough free seats",
 "code": "CLASSROOM_CAPACITY_EXCEEDED", "remainingSeats": 1, "requestedCount": 2}
```

## Présences quotidiennes

Un pointage est journalier et rattaché à l’inscription, sans granularité par cours ou demi-journée. `can_attendance_read` permet la lecture; `can_attendance_write` permet la saisie et la correction. Ces permissions sont attribuées par défaut à `ESTABLISHMENT_ADMIN` et sont assignables au personnel via les rôles et les postes. Le compte doit être actif et rattaché à l’établissement; les permissions du rôle global `ADMIN` ne donnent pas accès aux présences. Aucun accès parent n’est exposé.

Les états enregistrés sont `PRESENT`, `ABSENT` et `LATE` (retard, depuis V31). Un retard n’est compté ni dans les présents ni dans les absents. L’état `NON_RENSEIGNE` est calculé pour un élève sans ligne de pointage et ne peut pas être transmis à l’API. Aucun calendrier de jours ouvrés ou fériés n’est appliqué. La date doit seulement être comprise dans les bornes de l’année scolaire.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/attendance?date=YYYY-MM-DD`

Requiert `can_attendance_read`. Retourne une ligne par élève actif inscrit dans la classe et les totaux présents, absents, en retard (`lateCount`) et non renseignés. Le paramètre de requête facultatif `classroomId` (UUID) limite les élèves et tous les compteurs à cette salle active de la classe, de l’année et de l’établissement demandés. Exemple : `GET .../attendance?date=2026-02-12&classroomId=<uuid-salle>`. Sans filtre, toutes les salles sont incluses. Le champ `classroomId` de la réponse indique le filtre ou vaut `null` pour la classe entière.

```json
{
	"establishmentId": "<uuid-etablissement>",
	"academicYearId": "<uuid-annee>",
	"schoolClassId": "<uuid-classe>",
	"classroomId": null,
	"date": "2026-02-12",
	"presentCount": 1,
	"absentCount": 1,
	"lateCount": 0,
	"unreportedCount": 0,
	"entries": [
		{"studentId":"<uuid-eleve-1>","studentNumber":"STU-00000001","firstName":"Ada","lastName":"Lovelace","status":"PRESENT","absenceJustified":false,"comment":null,"createdBy":"teacher@example.org","updatedBy":"teacher@example.org","createdAt":"2026-02-12T08:05:00Z","updatedAt":"2026-02-12T08:05:00Z"},
		{"studentId":"<uuid-eleve-2>","studentNumber":"STU-00000002","firstName":"Grace","lastName":"Hopper","status":"ABSENT","absenceJustified":true,"comment":"Maladie signalée","createdBy":"teacher@example.org","updatedBy":"teacher@example.org","createdAt":"2026-02-12T08:06:00Z","updatedAt":"2026-02-12T08:06:00Z"}
	]
}
```

Une entrée non renseignée a `status: "NON_RENSEIGNE"`, `absenceJustified: false`, et ses champs de pointage/commentaire/audit valent `null`. Année, classe ou salle demandée absente/inactive/hors périmètre (y compris salle d’une autre classe/année/école) : `404`; date ou UUID de salle invalide, ou date hors année : `400`; permission absente : `403`.

### `PUT /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/attendance/{date}`

Requiert `can_attendance_write`. `classroomId` est obligatoire dans le corps, même si la classe ne comporte qu’une seule salle. Il doit identifier une salle active appartenant à la classe, à l’année et à l’établissement de l’URL. Chaque élève transmis doit être activement inscrit dans cette salle ; un élève d’une autre salle de la même classe est refusé. Upsert idempotent par inscription et date : une répétition avec les mêmes valeurs ne crée pas de doublon et ne change pas les horodatages; les élèves omis restent inchangés. Pour changer une ligne existante, le client doit transmettre `expectedUpdatedAt` égal à son `updatedAt` courant; une version absente ou périmée renvoie `409 Conflict`. Une répétition strictement identique peut omettre cette version. Les corrections valides mettent à jour `updatedBy` et `updatedAt`, en conservant `createdBy` et `createdAt`. La classe est verrouillée pendant la validation et l’écriture, comme lors des changements de salle, pour empêcher un transfert de rendre le lot incohérent. Les entrées identiques répétées dans le même lot sont acceptées; deux entrées contradictoires pour le même élève rejettent tout le lot. Le lot entier est validé avant écriture et exécuté dans une transaction.

```json
{
	"classroomId": "<uuid-salle>",
	"entries": [
		{"studentId":"<uuid-eleve-1>","status":"PRESENT"},
		{"studentId":"<uuid-eleve-2>","status":"ABSENT","absenceJustified":true,"comment":"Maladie signalée"}
	]
}
```

Les horodatages `createdAt` et `updatedAt` des présences sont générés en UTC à la microseconde, afin que les valeurs retournées après écriture restent identiques après relecture en base. Le client transmet le `updatedAt` reçu sans le modifier dans `expectedUpdatedAt`.

Pour corriger ultérieurement cette absence, transmettre la version `updatedAt` retournée par la feuille : `{"classroomId":"<uuid-salle>","entries":[{"studentId":"<uuid-eleve-2>","status":"PRESENT","expectedUpdatedAt":"2026-02-12T08:06:00Z"}]}`. Une répétition sans changement peut réutiliser l’entrée sans version; toute correction différente exige la version courante.

`absenceJustified` est facultatif, vaut `false` par défaut et ne peut être vrai que pour `ABSENT`. Le commentaire est facultatif et limité à 500 caractères. La réponse `200 OK` retourne la feuille recalculée pour la salle choisie, avec `classroomId` renseigné ; les élèves et compteurs des autres salles sont exclus. La salle est contrôlée via l’inscription existante : aucun pointage historique n’est supprimé et l’unicité par inscription/date est conservée. Cette évolution ne nécessite pas de migration de données.

Salle absente, `null` ou UUID mal formé dans le corps, lot vide, entrée `null`, élève non inscrit dans cette salle/classe/année, doublons contradictoires, date invalide ou justification incohérente : `400`; contexte ou salle absente/inactive/hors périmètre : `404`; JWT absent/invalide : `401`; permission, compte ou licence insuffisants : `403`; écriture concurrente incompatible : `409`; l’écriture partielle du lot est annulée.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/attendance?from=YYYY-MM-DD&to=YYYY-MM-DD`

Requiert `can_attendance_read`. Les bornes sont inclusives, ordonnées, situées dans l’année et limitées à 366 jours. `records` ne contient que les jours réellement pointés; une journée sans pointage n’est jamais convertie en présence ou absence. L’historique demeure accessible après archivage de l’élève ou de sa classe, tant que le compte appelant est actif et rattaché à l’établissement.

```json
{
	"establishmentId":"<uuid-etablissement>",
	"academicYearId":"<uuid-annee>",
	"studentId":"<uuid-eleve>",
	"from":"2026-02-01",
	"to":"2026-02-28",
	"records":[
		{"date":"2026-02-12","status":"ABSENT","absenceJustified":true,"comment":"Maladie signalée","createdBy":"teacher@example.org","updatedBy":"teacher@example.org","createdAt":"2026-02-12T08:05:00Z","updatedAt":"2026-02-12T08:05:00Z"}
	]
}
```

Élève sans inscription dans l’année, établissement ou année absents : `404`; plage invalide, hors année ou supérieure à 366 jours : `400`; permission absente ou établissement hors périmètre : `403`.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/attendance/search?from=YYYY-MM-DD&to=YYYY-MM-DD`

Requiert `can_attendance_read`. Mêmes règles et mêmes erreurs, avec `page` (défaut 0) et `size` (défaut 10, de 1 à 100). Réponse paginée des pointages (`content`), du plus récent au plus ancien.

## Frais et paiements scolaires

Les types de frais sont communs à toutes les années d’un établissement. Les six types système sont garantis lors de la création d’une année et restent immuables (`system: true`). Les types personnalisés (`system: false`) sont créables et renommables ; seule leur suppression est interdite dès qu’une définition de frais les référence, même sans créance ni paiement, même si le frais est désactivé ou l’année archivée. Chaque nouvelle définition de frais doit référencer un type actif (`feeTypeId`); le code et le nom du type sont copiés dans la définition pour préserver l’historique. Les frais sont définis dans le périmètre d’une année scolaire, avec une portée facultative sur une ou plusieurs classes, ou sur un élève. `schoolClassIds` permet de sélectionner plusieurs classes simultanément ; l’ancien champ `schoolClassId` reste accepté pour une seule classe. Un frais sans sélection de classes ni `studentId` s’applique à toute l’année. Sa création crée immédiatement une créance pour chaque élève actuellement inscrit qui correspond à la portée. Une créance conserve une copie du montant, de la devise, de l’échéance et des informations de l’élève; le frais d’origine n’est pas modifiable par l’API. Les nouvelles inscriptions appliquent automatiquement les frais de leur classe ; `POST .../apply` permet également de les réappliquer sans créer de doublons.

La migration vers ce modèle désactive les anciennes définitions ciblées par niveau afin de ne pas les convertir en frais globaux. Les créances et paiements déjà enregistrés sont conservés.

La migration V4 ajoute la table `tuition_fee_classes` et reprend les affectations existantes à une seule classe. Les frais annuels ou individuels conservent leur portée. Le nom du frais reste unique par établissement et année : sélectionner plusieurs classes crée une seule définition, sans dupliquer son nom.

Les montants sont positifs, au plus deux décimales, et la devise est un code de trois lettres. Les paiements sont enregistrés manuellement, immuables et associés à une seule créance. Le solde est recalculé depuis l’historique; un paiement supérieur au solde est refusé. Les permissions financières sont attribuées au rôle `ESTABLISHMENT_ADMIN`.

Pour les quatre routes du catalogue ci-dessous, `establishmentId` et `feeTypeId` sont des UUID. L’utilisateur doit être authentifié, appartenir au périmètre autorisé de l’établissement et disposer de la fonctionnalité `TUITION`. Les contrôles existants de licence et d’isolation restent appliqués : JWT absent/invalide `401`, permission ou licence manquante `403`, établissement ou type absent, inactif ou étranger au périmètre `404`, UUID ou corps invalide `400`. Les erreurs métier utilisent `application/problem+json`.

### `GET /api/v1/establishments/{establishmentId}/tuition-fee-types`

Requiert `can_tuition_fee_type_read`. Aucun corps ni paramètre de requête. Réponse `200 OK` : tableau des types actifs, système et personnalisés, triés par libellé. Avant la création d’une première année, le tableau peut être vide. Chaque élément contient `id`, `establishmentId`, `code`, `name`, `enabled`, `system`, `createdAt` et `updatedAt`.

```json
[{
  "id": "44444444-4444-4444-8444-444444444444",
  "establishmentId": "33333333-3333-4333-8333-333333333333",
  "code": "SCOLARITE",
  "name": "Scolarité",
  "enabled": true,
  "system": true,
  "createdAt": "2026-08-01T10:00:00Z",
  "updatedAt": "2026-08-01T10:00:00Z"
}]
```

### `POST /api/v1/establishments/{establishmentId}/tuition-fee-types`

Requiert `can_tuition_fee_type_create`. Crée un type personnalisé (`system: false`). Corps : `code` non vide, 40 caractères maximum, normalisé en majuscules et conforme à `[A-Z][A-Z0-9_]*` ; `name` non vide, 100 caractères maximum. Les espaces de début et fin sont retirés. `system` est attribué exclusivement par le serveur.

```json
{"code":"TRANSPORT","name":"Transport scolaire"}
```

Réponse `201 Created` avec les mêmes champs que les éléments de la liste. Code ou libellé déjà utilisé (y compris par un type désactivé), ou réservé aux six types système, sans distinction de casse : `409 Conflict`. Les codes et libellés système sont réservés même avant la création d’une année.

### `PATCH /api/v1/establishments/{establishmentId}/tuition-fee-types/{feeTypeId}`

Requiert `can_tuition_fee_type_update`. Renomme un type personnalisé actif avec `{"name":"Transport annuel"}` (`name` non vide, 100 caractères maximum, espaces externes retirés). Le code reste inchangé. Le renommage reste possible si le type est utilisé ; le libellé déjà copié dans les définitions de frais et l’historique financier reste inchangé.

Réponse `200 OK` avec le type mis à jour. Type système, libellé déjà utilisé ou réservé : `409 Conflict`. Pour un type système, le détail est `System fee types cannot be modified or deleted` ; aucune modification n’est enregistrée.

### `PUT /api/v1/establishments/{establishmentId}/tuition-fee-types/{feeTypeId}/certificate-requirement`

Requiert `can_tuition_fee_type_update`. Corps : `{"required": true}` (booléen obligatoire). Exige, ou non, que ce type de frais soit soldé avant la délivrance du certificat de scolarité. Permis aussi sur un type système, dont le code et le libellé restent protégés.

Réponse `200 OK` avec le type mis à jour (`certificateRequired`). Corps invalide : `400`. Type absent, désactivé ou hors périmètre : `404`.

### `DELETE /api/v1/establishments/{establishmentId}/tuition-fee-types/{feeTypeId}`

Requiert `can_tuition_fee_type_delete`. Aucun corps. Désactive uniquement un type personnalisé actif qui n’a jamais été référencé par une définition de frais de cet établissement. Réponse `204 No Content`, sans corps ; le type disparaît de la liste active. Un type déjà désactivé renvoie `404`.

Type système : `409 Conflict`, détail `System fee types cannot be modified or deleted`. Type personnalisé déjà utilisé : `409 Conflict`, détail `A fee type already used by a fee cannot be deleted`. La présence d’une définition suffit, même sans créance ni paiement, même désactivée ou rattachée à une année archivée. Le type reste actif après le refus. Le contrôle est sérialisé avec la création des frais pour empêcher une suppression concurrente d’un type en cours d’utilisation.

### `GET /api/v1/establishments/{establishmentId}/payment-methods`

Requiert `can_tuition_read`. Retourne les moyens de paiement configurés pour l’établissement.

### `PUT /api/v1/establishments/{establishmentId}/payment-methods`

Requiert `can_payment_method_update`. Remplace la liste des méthodes acceptées; la liste ne peut pas être vide. Les codes sont normalisés en majuscules et doivent être uniques.

```json
{
	"methods": [
		{"code": "CASH", "name": "Espèces"},
		{"code": "BANK_TRANSFER", "name": "Virement bancaire"}
	]
}
```

Réponse `200 OK` avec les méthodes actives enregistrées. Une méthode non configurée ou désactivée ne peut pas être utilisée pour encaisser un paiement.

### `PATCH /api/v1/establishments/{establishmentId}/payment-methods/{code}`

Requiert `can_payment_method_update`. Modifie le libellé d’un moyen actif avec `{"name":"Paiement espèces"}`. Les reçus déjà émis conservent le libellé historique.

### `DELETE /api/v1/establishments/{establishmentId}/payment-methods/{code}`

Requiert `can_payment_method_delete`. Désactive logiquement un moyen de paiement, sans modifier les paiements et reçus existants. Réponse `204 No Content`; un code inconnu ou déjà désactivé renvoie `404`.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees`

Requiert `can_tuition_read`. Retourne les définitions de frais de l’année scolaire, avec `schoolClassIds` contenant toutes les classes ciblées. Le tableau est vide pour une portée annuelle ou individuelle. `schoolClassId` conserve sa valeur pour une seule classe et vaut `null` pour plusieurs classes. `scope` vaut `SCHOOL_CLASS` dans les deux cas. `billed` vaut `true` dès qu’au moins un élève doit le frais ; il est absent des autres réponses contenant un frais.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees`

Requiert un JWT Bearer et `can_tuition_create`, dans le périmètre de gestion de l’établissement avec la fonctionnalité `TUITION` active. Les paramètres de chemin `establishmentId` et `academicYearId` sont des UUID obligatoires ; l’année doit être active dans cet établissement. Aucun paramètre de requête.

Crée un seul frais et ses créances pour les élèves inscrits correspondants.

Le corps accepte aussi `paymentTerms` (facultatif), de la forme `PaymentPlanTerms` décrite dans la section des règles de paiement (`mode`, `chargeMode`, acompte, conditions, échéances et périodicité). Sa présence exige **également** `can_payment_plan_create` ; sans cette permission, réponse `403` avant toute écriture. Si fourni, le serveur crée une version par défaut propre au nouveau frais et à son année, puis initialise les échéanciers des élèves déjà inscrits avec ces règles. Le frais, la version et toutes les créances/échéances sont enregistrés dans une seule transaction : toute incohérence (dont un total de tranches incomplet) renvoie `400` et annule l’ensemble. Les futures inscriptions réutilisent ces règles par défaut. Les portées du frais s’appliquent sans ressaisie dans les règles. Aucun frais ni échéancier préexistant n’est modifié. Sans `paymentTerms`, le contrat et le comportement historiques sont conservés.

`deferralApprovalReason` (facultatif, 1 000 caractères) vaut accord écrit lorsque la modalité applicable reporte le paiement et exige une approbation. Sa présence exige `can_payment_schedule_override` (`403` sinon) et le motif est tracé dans l’échéancier. Sans lui, une créance soumise à approbation renvoie `400` et rien n’est enregistré.

Exemple de règlement intégré : `"paymentTerms":{"mode":"DEFERRED","chargeMode":"ANNUAL","installments":[{"label":"Solde","due":{"anchor":"FIXED","date":"2026-10-31"}}]}`.

 `description` (500 caractères maximum) est facultative, sauf pour le type système `AUTRES` (`400`, `code: FEE_DESCRIPTION_REQUIRED`). Elle distingue les achats divers (tenues, APE) et figure dans les réponses.

 Le corps JSON contient `name` (non vide, 120 caractères maximum), `feeTypeId` (UUID d’un type actif de cet établissement), `amount` (strictement positif, au plus 10 chiffres avant et 2 après la virgule), `currency` (3 lettres, normalisées en majuscules) et `dueDate` (date ISO comprise dans l’année scolaire).

La sélection facultative détermine la portée :

- `schoolClassIds` : tableau non vide d’UUID distincts et non nuls, pour affecter le même frais à plusieurs classes simultanément ; une liste d’une seule classe est également acceptée.
- `schoolClassId` : UUID d’une seule classe, conservé pour compatibilité ; ne peut pas être fourni avec `schoolClassIds`.
- `studentId` : UUID d’un élève inscrit dans cette année ; ne peut être combiné avec aucun ciblage de classe.
- Sans sélection de classe et sans élève (champs absents ou `null`), le frais s’applique à toute l’année. Une liste vide est refusée pour éviter une portée annuelle involontaire.

Toutes les classes sélectionnées doivent être actives dans le même établissement et la même année. Le montant, la devise et l’échéance s’appliquent à chaque élève concerné ; le montant n’est pas partagé entre les classes. La requête est atomique : une seule classe invalide empêche la création du frais et de toutes ses créances.

```json
{
	"name": "Frais de scolarité - période 1",
	"feeTypeId": "<uuid-type-frais>",
	"amount": 125000,
	"currency": "XOF",
	"dueDate": "2026-10-31",
	"schoolClassIds": ["<uuid-classe-A>", "<uuid-classe-B>"]
}
```

Réponse `201 Created` avec `fee` (incluant `feeTypeId`, `feeTypeCode`, `feeTypeName`, `schoolClassIds`, `scope` et le champ historique `schoolClassId`) et `chargesCreated`, nombre total de créances créées sur toutes les classes choisies. `scope` reste `SCHOOL_CLASS` pour une ou plusieurs classes ; `schoolClassId` vaut l’unique UUID s’il n’y en a qu’un, sinon `null`. `schoolClassIds` contient la sélection persistée, sans ordre garanti. Les élèves des autres classes ne sont pas facturés et une classe sans élève peut être sélectionnée sans créer immédiatement de créance.

Erreurs : corps/UUID/montant/devise/échéance invalide, tableau vide ou contenant des doublons/valeurs nulles, combinaison de champs de portée incompatible : `400 Bad Request`. JWT absent, invalide ou expiré : `401 Unauthorized`. Permission, licence ou accès à l’établissement refusé : `403 Forbidden`. Type, classe, élève ou année absents, désactivés ou hors périmètre : `404 Not Found`. Nom déjà utilisé dans l’année, y compris pour une autre sélection de classes : `409 Conflict`.

### `PUT /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees/{feeId}`

Requiert `can_tuition_create`. Modifie un frais actif, avec les mêmes données qu’à la création.

Corps : `name` (obligatoire, 120 caractères), `feeTypeId`, `description` (500 caractères ; obligatoire pour le type `AUTRES`), `amount`, `currency`, `dueDate` (dans l’année scolaire), `schoolClassIds`, `studentId`, `paymentTerms`, `removePaymentTerms` et `deferralApprovalReason` (facultatif, mêmes règles qu’à la création, `can_payment_schedule_override` requis). `schoolClassIds` est la liste **complète** voulue pour un frais de classes ; elle est vide ou absente pour un frais annuel ou individuel, et incompatible avec `studentId`.

`paymentTerms` remplace le règlement propre au frais (`can_payment_plan_create` requis). `removePaymentTerms: true` le retire : le frais suit alors le modèle de son type (`can_payment_plan_delete` requis). Les deux sont incompatibles ; sans eux, le règlement actuel est conservé, y compris si le type change. Les anciennes versions restent consultables.

- Tant qu’aucun élève ne doit le frais (`billed: false`), tout ce qui précède est modifiable. Un montant que les tranches propres au frais ne permettent pas de répartir est refusé (`400`).
- Dès qu’un élève le doit, seuls le nom, la description et l’ajout de classes restent possibles. Changer le type, le montant, la devise, l’échéance, la portée ou le règlement, ou retirer une classe, renvoie `409` avec `code: FEE_ALREADY_BILLED`.
- Les créances et reçus existants conservent leur nom d’origine. Les élèves inscrits nouvellement concernés (classe ajoutée ou portée changée) sont facturés dans la même transaction ; sinon, aucune créance n’est créée. Un élève visé individuellement doit être inscrit.

```json
{"name":"Inscription","feeTypeId":"<uuid-type-frais>","description":null,"amount":100000,"currency":"XAF","dueDate":"2026-12-12","schoolClassIds":["<uuid-classe>"]}
```

Réponse `200 OK` : `fee` et `chargesCreated`. Erreurs : données, portée ou échéance invalides, report à approuver sans motif : `400` ; droit, licence ou périmètre insuffisant : `403` ; frais, année ou classe ajoutée introuvable : `404` ; nom déjà utilisé : `409`.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees/{feeId}/classes`

Requiert `can_tuition_create`. Ajoute des classes à un frais qui en cible déjà, puis crée dans la même transaction les créances de leurs élèves inscrits. Le montant, l’échéance, les classes et les créances existantes ne changent pas ; aucune classe ne peut être retirée.

Corps : `{"schoolClassIds":["<uuid-classe>"],"deferralApprovalReason":null}`. `schoolClassIds` contient de 1 à 100 classes de l’établissement ; celles déjà ciblées sont ignorées, l’appel peut donc être répété. `deferralApprovalReason` est facultatif, avec les mêmes règles qu’à la création du frais (`can_payment_schedule_override` requis).

Réponse `200 OK` : `fee` et `chargesCreated`, comme à la création. Erreurs : liste vide, frais annuel ou individuel, report à approuver sans motif : `400` ; droit, licence ou périmètre insuffisant : `403` ; frais, classe ou année absents, désactivés ou d’un autre établissement : `404`.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees/{feeId}/apply`

Requiert `can_tuition_apply`. Applique la définition aux inscriptions présentes de toutes les classes ciblées, utile après l’ajout de nouveaux élèves. La sélection de classes persistée est réutilisée ; un frais pour plusieurs classes ne devient jamais annuel lors de la réapplication. L’opération est idempotente : une créance existante n’est pas dupliquée. Réponse `200 OK` avec `chargesCreated`, total des nouvelles créances.

Corps facultatif : `{"deferralApprovalReason":"Accord de la direction"}`, avec les mêmes règles qu’à la création du frais (`can_payment_schedule_override` requis).

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/tuition-fees`

Requiert `can_tuition_read`. Retourne les créances de l’élève, leurs paiements, le total payé, le solde et l’indicateur `overdue`, triées par prochaine échéance.

- `overdueBalance` : reste dû des seules échéances dépassées, délai de grâce compris ; `balance` reste le solde total.
- `nextDueDate` : prochaine échéance non soldée, `null` si rien n’est dû. `dueDate` reste la date générale du frais.
- `closedByCancellation` : `true` si le solde a été fermé par l’annulation de l’inscription, et non réglé. Une réinscription recalcule alors le reste à payer.
- `payments[].reversedAmount` : part annulée ou remboursée, `0` sinon.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees/outstanding`

Requiert `can_tuition_outstanding_read`. Retourne une page des créances de l’année dont le solde est positif ; `overdue` distingue celles dont une échéance est dépassée, délai de grâce compris.

| Paramètre | Défaut | Règles |
|---|---|---|
| `page`, `size` | `0`, `20` | Entier ≥ 0 ; entier de 1 à 100. |
| `search` | — | 100 caractères au plus. Nom complet dans les deux ordres ou numéro, insensible à la casse et aux accents ; `%` et `_` sont cherchés littéralement. |
| `dueStatus` | — | `OVERDUE` : créances en retard ; `NOT_OVERDUE` : les autres ; absent : toutes. Toute autre valeur : `400`. |
| `feeTypeId` | — | Type de frais de la créance. Un type d’un autre établissement ne donne aucun résultat. |
| `schoolClassId` | — | Classe de l’inscription non annulée de l’élève pour l’année. |

Tri : ordre de paiement s’il est activé, puis prochaine échéance, puis identifiant.

```json
{
  "content": [],
  "page": 0, "first": true, "last": true, "totalElements": 0, "totalPages": 0,
  "totals": [{"currency": "XAF", "balance": 150000.00, "overdueBalance": 50000.00}]
}
```

`content` contient les mêmes objets que la liste des créances d’un élève. `totals` porte sur tout le résultat filtré, une ligne par devise, pas seulement sur la page ; `overdueBalance` est le reste dû des seules échéances dépassées. Erreurs : `400` pagination ou filtre invalide ; `403` permission ou licence ; `404` établissement ou année hors périmètre. Changement de contrat : cette route renvoyait auparavant un tableau JSON.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/tuition-fees/{chargeId}/payments`

Requiert `can_payment_record`. Enregistre un paiement partiel ou total avec une méthode configurée pour l’établissement. Si le modèle de paiement de la créance refuse ou encadre les versements inférieurs au montant attendu, les règles et codes de la section « Encaissement par type de frais » s’appliquent ; `derogationReason` exige alors `can_payment_schedule_override`. Le serveur attribue le numéro de reçu et l’horodatage; une référence externe est facultative.

```json
{
	"amount": 50000,
	"paymentMethodCode": "CASH",
	"reference": "CAISSE-2026-001"
}
```

Réponse `201 Created` avec le paiement, son `receiptNumber` et ses informations d’enregistrement. Créance absente ou hors périmètre : `404`; dépassement du solde : `409`; méthode inconnue ou montant invalide : `400`.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments`

Requiert `can_tuition_read` et la fonctionnalité `TUITION`. Historique paginé des versements de l’année, du plus récent au plus ancien.

| Paramètre | Défaut | Règles |
|---|---|---|
| `page`, `size` | `0`, `10` | Entier ≥ 0 ; entier de 1 à 100. |
| `search` | — | 100 caractères au plus. Nom dans les deux ordres, matricule ou numéro de reçu, sans tenir compte de la casse ni des accents. |
| `schoolClassId` | — | Classe de l’élève pour l’année. |
| `feeTypeId` | — | Type du frais réglé. |
| `from`, `to` | — | `YYYY-MM-DD`, facultatifs et indépendants, bornes comprises, dans le fuseau de l’établissement. `from` après `to` : `400`. |

```json
{
  "content": [{
    "id": "<uuid>", "receiptNumber": "REC-000001",
    "studentId": "<uuid>", "studentNumber": "STU-00000001", "studentFirstName": "Alex", "studentLastName": "Exemple",
    "schoolClassId": "<uuid>", "schoolClassName": "Sixième",
    "chargeId": "<uuid>", "feeId": "<uuid>", "feeName": "Scolarité", "feeTypeName": "Scolarité",
    "amount": 50000, "reversedAmount": 0, "currency": "XAF",
    "paymentMethodCode": "CASH", "paymentMethodName": "Espèces", "reference": null,
    "receivedAt": "2026-10-02T08:30:00Z", "recordedBy": "caisse@example.org", "description": null
  }],
  "page": 0, "first": true, "last": true, "totalElements": 1, "totalPages": 1,
  "totals": [{"currency": "XAF", "received": 50000, "reversed": 0}]
}
```

`totals` porte sur tout le résultat filtré, par devise. Un élève réinscrit n’apparaît qu’une fois par versement. Erreurs : `400` filtre invalide ; `403` permission ou licence ; `404` établissement ou année hors périmètre.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments/{paymentId}/receipt`

Requiert `can_payment_receipt_read`. Retourne le reçu JSON immuable : numéro unique, élève et frais tels qu’enregistrés, montant reçu, méthode, référence, auteur et solde après ce paiement. `reversedAmount` est la seule valeur actuelle : part du paiement annulée ou remboursée depuis, `0` sinon. Le reçu peut être retrouvé par l’identifiant du paiement; la réponse ne modifie pas l’historique.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments/{paymentId}/receipt/pdf`

Télécharge le reçu PDF d’un paiement déjà enregistré. JWT Bearer et `can_payment_receipt_read` requis, avec les mêmes contrôles de périmètre, année active et licence `TUITION` que le reçu JSON. Les trois paramètres de chemin sont des UUID obligatoires. Aucun paramètre de requête ni corps.

Réponse `200` : corps binaire `application/pdf`, `Content-Disposition: attachment` avec un nom `recu-<numéro>.pdf` nettoyé, `Content-Length` et `Cache-Control: no-store`. Le PDF A5 présente l’établissement, l’année, le numéro du reçu, l’élève et son matricule, le frais, la date et le moyen de paiement, la référence, l’auteur, le montant encaissé et le solde historique après ce paiement. La date de paiement utilise le fuseau configuré de l’établissement. Le nom/code actuels de l’établissement et le nom de l’année servent d’en-tête ; les montants, le moyen et les données de l’élève proviennent du reçu enregistré, sans recalcul selon les paiements suivants. Un paiement corrigé depuis porte une mention : « PAIEMENT ANNULÉ OU REMBOURSÉ EN TOTALITÉ », ou « Remboursé en partie » avec le montant. Aucune écriture financière ni nouveau numéro n’est créé lors d’un téléchargement.

Erreurs : `400` pour UUID invalide ; `401` sans authentification ; `403` pour permission/licence/périmètre refusés ; `404` pour paiement absent ou hors du contexte établissement/année ; `500` si la génération échoue, avec un message générique sans détail technique. Les erreurs utilisent le format habituel `application/problem+json`.

Exemple : `GET .../school-years/<année>/payments/<paiement>/receipt/pdf` avec `Authorization: Bearer <accessToken>` et `Accept: application/pdf`.

Le modèle source JasperReports 7 est `src/main/resources/reports/payment-receipt.jrxml`. Maven produit `target/classes/reports/payment-receipt.jasper` lors de `compile`. Les polices DejaVu Sans sont embarquées pour conserver les accents sans dépendre des polices du serveur. Compiler avec Java 21. Le front et l’API mis à jour doivent être utilisés ensemble.

Les définitions, créances et paiements ne disposent pas de routes de modification ou suppression afin de préserver l’historique financier.

### Gestion des postes

Les endpoints de gestion sont portés par le module `positions`. Ils nécessitent respectivement `can_position_read`, `can_position_create`, `can_position_update`, `can_position_assign_roles` et `can_position_delete`; ces permissions sont attribuées aux rôles `ADMIN` et `ESTABLISHMENT_ADMIN`. Le service limite ensuite un responsable au seul établissement auquel il est rattaché. Un poste (`Position`) appartient à un seul établissement. Une fiche de personnel référence son poste par `positionId`; les rôles effectifs d’un membre sont l’union de ses rôles directs et des rôles du poste. Un poste peut recevoir plusieurs rôles actifs du catalogue, y compris les rôles personnalisés créés par l’administration. `ADMIN` et `PARENT` sont réservés et ne peuvent pas être attribués à un poste. Tout rôle doté du périmètre PLATFORM ou de permissions plateforme est également refusé pour empêcher une délégation de périmètre.

#### `GET /api/v1/establishments/{establishmentId}/positions`

Retourne les postes actifs de l’établissement. Requiert `can_position_read`; un responsable qui cible un établissement hors périmètre reçoit `403`.

#### `POST /api/v1/establishments/{establishmentId}/positions`

Crée un poste dans l’établissement. Requiert `can_position_create` et le contrôle de périmètre du service.

```json
{
	"name": "Enseignant",
	"roleCodes": ["STAFF"]
}
```

`roleCodes` est facultatif et vaut `[]` par défaut; il peut contenir plusieurs codes de rôles actifs existants. Réponse `201 Created` avec l’objet poste, ses rôles et ses dates. Un nom déjà utilisé dans l’établissement renvoie `409`; un code inexistant, désactivé, `ADMIN` ou `PARENT` renvoie `400`.

#### `PATCH /api/v1/establishments/{establishmentId}/positions/{positionId}`

Renomme le poste avec `{"name":"Enseignant principal"}`. Requiert `can_position_update`. Réponse `200 OK`; poste absent, désactivé ou hors établissement renvoie `404`; un nom déjà utilisé renvoie `409`.

#### `PUT /api/v1/establishments/{establishmentId}/positions/{positionId}/roles`

Remplace entièrement les rôles hérités du poste, par exemple `{"roleCodes":["STAFF","LIBRARIAN"]}`. Requiert `can_position_assign_roles`. Les comptes actifs des titulaires sont synchronisés dans la même transaction; leurs rôles directs sont conservés. Réponse `200 OK`; un rôle inexistant, désactivé, `ADMIN` ou `PARENT` renvoie `400`.

#### `DELETE /api/v1/establishments/{establishmentId}/positions/{positionId}`

Désactive le poste. Requiert `can_position_delete`. La désactivation est refusée par `409 Conflict` tant qu’une fiche de personnel lui est rattachée. Réponse `204 No Content`.

## Élèves

Les élèves sont gérés par établissement par des employés autorisés. Le numéro d’élève est attribué automatiquement par une séquence globale (`STU-00000001`, `STU-00000002`, etc.), unique et immuable via l’API. L’archivage est logique; un élève archivé n’apparaît plus dans les listes et ne peut plus être consulté ou modifié.

### `GET /api/v1/establishments/{establishmentId}/students`

Requiert `can_student_read`. Retourne une page des élèves actifs de l’établissement, triés par nom, prénom et numéro. Le service vérifie le périmètre du responsable.

Paramètres de requête facultatifs : `page` (entier ≥ 0, défaut `0`), `size` (1 à 100, défaut `20`) et `search` (100 caractères maximum, sinon `400`), qui filtre sur le nom complet dans les deux ordres, le numéro interne ou le matricule national, sans tenir compte de la casse. Exemple : `GET .../students?search=diallo aw&page=0&size=10`. `status` limite la liste à un statut du dossier ; `status=ARCHIVED` est le seul moyen de lister les fiches archivées. Les notes de santé ne figurent jamais dans la liste (`healthNotes` vaut `null`).

Réponse `200 OK` :

```json
{
  "content": [
    {
      "id": "0b7e0c52-5c4e-4d0e-9a57-1a2f3b4c5d6e",
      "establishmentId": "7d2f4a10-8c3b-4e55-b1a9-2c6d7e8f9a0b",
      "studentNumber": "STU-00000003",
      "firstName": "Eve",
      "lastName": "Charlie",
      "dateOfBirth": null,
      "enabled": true,
      "status": "ACTIVE",
      "createdAt": "2026-10-25T12:00:00Z",
      "updatedAt": "2026-10-25T12:00:00Z"
    }
  ],
  "page": 1,
  "first": false,
  "last": true,
  "totalElements": 3,
  "totalPages": 2
}
```

`content` contient des objets de même forme que `GET /students/{studentId}`. Une page au-delà de la dernière renvoie `content` vide et `last: true`. Erreurs : `400` si `page` < 0, `size` hors de 1–100 ou non numérique ; `401` JWT absent/invalide ; `403` permission, licence ou périmètre insuffisant. Changement de contrat : cette route renvoyait auparavant un tableau JSON.

### `POST /api/v1/establishments/{establishmentId}/students`

Requiert `can_student_create`.

```json
{
	"firstName": "Ada",
	"lastName": "Lovelace",
	"dateOfBirth": "2016-02-29"
}
```

| Champ | Obligatoire | Règles |
|---|---|---|
| `firstName`, `lastName` | oui | 1 à 100 caractères, non blancs |
| `dateOfBirth` | non | Date ISO `AAAA-MM-JJ`, aujourd’hui ou dans le passé ; absente ou `null` : non renseignée |
| `healthNotes` | non | 4 000 caractères maximum, voir « Champ Santé de l’élève » |
| `gender` | non | `MALE` ou `FEMALE` |
| `placeOfBirth` | non | 150 caractères maximum |
| `nationalStudentNumber` | non | Matricule national : lettres, chiffres, `-` et `/`, 30 caractères maximum hors espaces. Enregistré en majuscules et sans espace ; unique dans l’établissement, fiches archivées comprises. Distinct du `studentNumber` interne |

Un matricule national déjà porté par une autre fiche renvoie `409` avec `code: NATIONAL_STUDENT_NUMBER_TAKEN`, en création comme en modification.

Réponse `201 Created` avec la fiche créée, sa `dateOfBirth` (ou `null`) et son `studentNumber` généré. Une date de naissance future ou invalide renvoie `400`. Le numéro n’est pas fourni par le client. Établissement absent, désactivé ou hors périmètre renvoie `404`.

### `GET /api/v1/establishments/{establishmentId}/students/{studentId}`

Requiert `can_student_read`. Retourne la fiche; `healthNotes` n’est renseigné que pour un appelant ayant aussi `can_student_health_read`, sinon il vaut `null`. Une fiche absente, archivée ou hors périmètre renvoie `404`.

### `PATCH /api/v1/establishments/{establishmentId}/students/{studentId}`

Requiert `can_student_update`. Modifie partiellement `firstName`, `lastName`, `dateOfBirth`, `healthNotes`, `gender`, `placeOfBirth` ou `nationalStudentNumber`, avec les mêmes règles qu’à la création. Une chaîne vide efface `placeOfBirth` et `nationalStudentNumber` ; `gender` peut être corrigé, mais pas effacé. Une `dateOfBirth` absente ou `null` conserve la valeur enregistrée : elle peut être corrigée, mais pas effacée. Le numéro généré est immuable et ne peut pas être modifié via l’API. Au moins un de ces champs doit être fourni; fiche absente, archivée ou hors périmètre renvoie `404`.

```json
{
	"firstName": "Augusta"
}
```

### `DELETE /api/v1/establishments/{establishmentId}/students/{studentId}`

Requiert `can_student_delete`. Archive l’élève sans supprimer son historique. Réponse `204 No Content`; fiche absente, déjà archivée ou hors périmètre renvoie `404`. Un élève inscrit dans une année non terminée renvoie `409` : annuler d’abord l’inscription.

### `PATCH /api/v1/establishments/{establishmentId}/students/{studentId}/status`

Requiert `can_student_status_update`. Change le statut du dossier : `PRE_REGISTERED`, `ACTIVE`, `TRANSFERRED`, `LEFT` ou `ARCHIVED`.

```json
{"status":"TRANSFERRED","reason":"Déménagement","effectiveDate":"2026-12-01","destinationSchool":"École B"}
```

`reason` (500 caractères) est obligatoire pour `TRANSFERRED` et `LEFT`. `destinationSchool` (200 caractères) n’est accepté que pour `TRANSFERRED`. `effectiveDate` est facultative. Réponse `200 OK` avec la fiche.

- `ACTIVE` ne se choisit pas : toute inscription (création, encaissement ou import) active le dossier. L’annulation de la dernière inscription le ramène à `PRE_REGISTERED`.
- Une inscription active dans une année non terminée interdit tout départ ou archivage : `409`, annuler d’abord l’inscription.
- Un dossier `TRANSFERRED` ou `LEFT` doit repasser à `PRE_REGISTERED` avant une nouvelle inscription ; sinon l’inscription renvoie `409` avec `code: "STUDENT_REINTEGRATION_REQUIRED"`.
- Un dossier `ARCHIVED` ne peut que revenir à `PRE_REGISTERED`. `ARCHIVED` équivaut à `enabled: false` et à `DELETE .../students/{studentId}`.

Chaque `409` porte un `code` stable, à utiliser plutôt que `detail` :

| `code` | Situation |
|---|---|
| `STUDENT_ACTIVE_ENROLLMENT` | Une inscription active doit d’abord être annulée. Aussi renvoyé par `DELETE .../students/{studentId}`. |
| `STUDENT_ACTIVATION_BY_ENROLLMENT_ONLY` | `ACTIVE` demandé, quel que soit le statut actuel. |
| `STUDENT_STATUS_UNCHANGED` | Le dossier a déjà ce statut. |
| `STUDENT_REINTEGRATION_REQUIRED` | Dossier `ARCHIVED` à remettre d’abord en `PRE_REGISTERED`. |

Erreurs : `400` corps invalide ; `403` permission ou licence ; `404` élève absent ou hors périmètre.

### `GET /api/v1/establishments/{establishmentId}/students/{studentId}/status-history`

Requiert `can_student_read`. Réponse `200 OK` : tableau, du plus récent au plus ancien, de `id`, `fromStatus` (`null` à la création), `toStatus`, `reason` (`null` pour un changement automatique), `effectiveDate`, `destinationSchool`, `changedBy` et `changedAt`. L’historique commence avec la migration V35 : aucun changement antérieur n’est reconstitué. `404` si l’élève est absent ou hors périmètre.

## Import d’élèves par fichier CSV (V26)

L’import crée, pour chaque ligne, la fiche élève, son inscription dans l’année scolaire de l’URL et son tuteur. Il est **asynchrone** : le dépôt répond immédiatement, puis le client interroge l’import jusqu’à l’état `COMPLETED` ou `FAILED` (une requête toutes les 2 secondes convient). Il est aussi **atomique** : si une seule ligne est invalide, aucun élève n’est enregistré et toutes les erreurs détectées sont retournées. Il suffit de corriger le fichier et de le déposer à nouveau.

### Format du fichier

UTF-8 ou Windows-1252 (CSV d’un Excel français), séparateur `;`, `,` ou tabulation détecté sur l’en-tête, 1 Mo et 500 élèves maximum. La première ligne contient les noms de colonnes, dans un ordre libre ; accents, majuscules, espaces et tirets sont tolérés (« Prénom élève » vaut `prenom_eleve`). Une colonne inconnue ou en double est refusée. Les lignes vides sont ignorées.

| Colonne | Obligatoire | Règles |
| --- | --- | --- |
| `nom_eleve`, `prenom_eleve` | oui | 100 caractères maximum |
| `date_naissance` | non | `JJ/MM/AAAA` ou `AAAA-MM-JJ`, aujourd’hui ou dans le passé |
| `classe` | oui | Classe (« Sixième », code « 6 ») ou salle (« Sixième A », « 6 A »). La classe doit exister ; la salle peut être créée plus tard. Une classe à salle unique y affecte l’élève. Comparaison sans accents ni casse |
| `nom_tuteur`, `prenom_tuteur` | oui | 100 caractères maximum |
| `type_tuteur` | non | `père`, `mère`, `oncle`, `tante`, `frère`, `sœur` ou `autre` |
| `email_tuteur` | non | Adresse valide, 254 caractères maximum |
| `sexe` | non | `M`, `F`, `masculin` ou `féminin` |
| `lieu_naissance` | non | 150 caractères maximum |
| `matricule_national` | non | Mêmes règles que `nationalStudentNumber` ; un doublon dans le fichier ou l’établissement est refusé |

```csv
nom_eleve;prenom_eleve;date_naissance;classe;nom_tuteur;prenom_tuteur;type_tuteur;email_tuteur
Exemple;Ada;05/03/2015;Sixième A;Exemple;Hélène;Mère;helene@example.org
Exemple;Paul;2013-02-01;Cinquième;Exemple;Hélène;Mère;helene@example.org
Modèle;Marc;;Cinquième;Modèle;Jean;Oncle;
```

### Règles métier

- **Élèves sans salle** : une salle absente ne bloque pas l’import : l’élève est inscrit dans sa classe, sans salle (`classroomId: null`), dans ces cas : la classe n’a pas encore de salle, ou la salle indiquée n’existe pas encore (« Sixième C ») ; la classe a plusieurs salles et la ligne n’indique que la classe ; la salle indiquée est pleine. `withoutClassroomCount` donne le nombre d’élèves concernés. Pour les affecter ensuite : créer la salle, repérer les inscriptions dont `classroomId` vaut `null` avec `GET .../school-years/{academicYearId}/enrollments`, puis appeler `PATCH .../school-years/{academicYearId}/enrollments/{enrollmentId}` avec `{"classroomId": "<uuid-salle>"}` (permission `can_enrollment_update`). Tant qu’un élève n’a pas de salle, l’appel des présences ne peut pas être enregistré pour lui. Une classe inconnue reste une erreur, car elle détermine les frais de l’élève. Après le nom de la classe, seul un groupe de 3 caractères au plus est considéré comme une salle future : « Sixième bilingue » est refusé si cette classe n’existe pas.
- **Frais** : par dérogation à l’inscription manuelle, aucun paiement n’est exigé. Les frais applicables deviennent des créances impayées, à encaisser ensuite normalement. L’inscription porte `advanceAccepted: true` et l’auteur de l’import dans `paymentDecisionBy`.
- **Tuteur avec e-mail** : mêmes règles que l’ajout manuel (fiche ou compte existant réutilisé, sinon invitation valable 48 heures). Un tuteur présent sur plusieurs lignes ne reçoit qu’une invitation. Une même adresse portant deux noms différents dans le fichier est refusée.
- **Tuteur sans e-mail** : une nouvelle fiche est créée pour chaque ligne, sans accès au portail et sans rapprochement par nom, afin de ne pas confondre des homonymes. Son `email` vaut `null`. Pour lui donner accès, renseigner son adresse avec `PATCH .../students/{studentId}/guardians/{guardianId}`.
- **Doublons** : une ligne ayant les mêmes nom, prénom et date de naissance (ou absence de date) qu’une autre ligne ou qu’un élève actif de l’établissement est refusée. L’import ne réinscrit donc pas un élève existant et n’accepte qu’un tuteur par élève ; les suivants s’ajoutent par `POST .../students/{studentId}/guardians`.
- **Confidentialité** : le fichier n’est jamais conservé. Si l’application s’arrête pendant un import, celui-ci passe à `FAILED` avec `INTERRUPTED` au redémarrage et le fichier doit être déposé à nouveau.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/student-imports`

Dépose un fichier en `multipart/form-data`, dans la partie `file`. Le paramètre facultatif `deferralApprovalReason` (1 000 caractères) approuve les reports de paiement soumis à accord ; il exige `can_payment_schedule_override`. Sans lui, un tel report fait échouer l’import, sans rien enregistrer.

Requiert `can_student_import`, `can_student_create`, `can_enrollment_create` et `can_guardian_link`. `can_student_import` est attribuée à `ESTABLISHMENT_ADMIN` ; les autres rôles doivent la recevoir explicitement. Les fonctionnalités de licence `STUDENT_RECORDS` et `SCHOOL_MANAGEMENT` doivent être actives, ainsi que `TUITION` si des frais s’appliquent. Le périmètre et la licence sont revérifiés pendant l’exécution.

```sh
curl -X POST "$API/api/v1/establishments/$SCHOOL/school-years/$YEAR/student-imports" \
  -H "Authorization: Bearer $TOKEN" -F "file=@eleves.csv;type=text/csv"
```

Réponse `202 Accepted`, avec l’URL de suivi dans l’en-tête `Location` et l’import à l’état `PENDING` (même corps que la consultation ci-dessous).

| Code | Cause |
| --- | --- |
| `400` | Partie `file` absente ; fichier vide, illisible, trop volumineux ou de plus de 500 élèves ; colonne obligatoire absente, inconnue ou en double. `detail` précise la cause |
| `401` | JWT absent, invalide ou expiré |
| `403` | Permission, périmètre ou licence manquants |
| `404` | Établissement ou année scolaire absents, inactifs ou hors périmètre |
| `413` | Fichier supérieur à la limite d’envoi du serveur (10 Mo) |

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/student-imports/{importId}`

Retourne l’avancement ou le résultat. Requiert `can_student_import`, avec le même périmètre et les mêmes licences `STUDENT_RECORDS` et `SCHOOL_MANAGEMENT`. Réponse `200 OK` :

```json
{
	"id": "<uuid-import>",
	"establishmentId": "<uuid-ecole>",
	"academicYearId": "<uuid-annee>",
	"status": "FAILED",
	"totalRows": 3,
	"importedCount": 0,
	"withoutClassroomCount": 0,
	"invitationCount": 0,
	"failedInvitationCount": 0,
	"failureCode": "INVALID_ROWS",
	"requestedBy": "secretariat@example.org",
	"createdAt": "2026-12-12T09:00:00Z",
	"startedAt": "2026-12-12T09:00:00.020Z",
	"finishedAt": "2026-12-12T09:00:00.310Z",
	"errors": [
		{"line": 3, "column": "classe", "code": "UNKNOWN_CLASS", "message": "Classe introuvable dans l’établissement"}
	]
}
```

- `status` : `PENDING`, `PROCESSING`, `COMPLETED` ou `FAILED`.
- `failureCode`, `null` sauf en cas d’échec : `INVALID_ROWS` (voir `errors`), `ACCESS_DENIED` (accès, licence ou ressource manquants à l’exécution, par exemple `TUITION` alors que des frais s’appliquent), `QUOTA_EXCEEDED` (le fichier dépasse le nombre d’élèves permis par l’abonnement), `INTERRUPTED` ou `INTERNAL_ERROR`.
- `invitationCount` : invitations à envoyer. Les e-mails partent après l’enregistrement des élèves ; `failedInvitationCount` compte les envois refusés et peut encore évoluer juste après `COMPLETED`. Ces échecs n’annulent pas l’import.
- `errors[].line` : numéro de ligne dans le fichier, en-tête compris. `column` vaut `null` si l’erreur concerne toute la ligne.
- `errors[].code` : `REQUIRED`, `INVALID_VALUE`, `TOO_MANY_COLUMNS`, `UNKNOWN_CLASS`, `AMBIGUOUS_CLASS`, `DUPLICATE_IN_FILE`, `STUDENT_ALREADY_EXISTS`, `GUARDIAN_CONFLICT` ou `PAYMENT_PLAN_CONFLICT` (plusieurs modalités de paiement sans choix par défaut, ou report soumis à accord). `CLASSROOM_REQUIRED`, `CLASS_WITHOUT_CLASSROOM` et `CLASSROOM_FULL` ne sont plus produits mais restent lisibles dans les anciens imports.

Erreurs : `401`, `403`, et `404` si l’import n’existe pas dans cet établissement et cette année.

## Certificat de scolarité (V27)

Les permissions `can_enrollment_certificate_read` et `can_enrollment_certificate_send` sont distinctes et attribuées à `ESTABLISHMENT_ADMIN` ; les autres rôles doivent les recevoir explicitement. Le modèle Jasper est `src/main/resources/reports/enrollment-certificate.jrxml`. Les deux routes renvoient aussi `401` sans jeton valide et `403` si la permission, le périmètre ou la licence manque. Aucun certificat n’est conservé ni numéroté.

### Frais exigés

Le certificat n’est délivré que si l’élève a **entièrement soldé** les types de frais exigés par l’établissement (`certificateRequired`, réglé par `PUT .../tuition-fee-types/{feeTypeId}/certificate-requirement`). Au départ, seul le type système `INSCRIPTION` est exigé. La règle s’applique au téléchargement et à l’envoi, y compris pour une année passée.

- Un paiement partiel, une avance acceptée ou un report ne suffit pas ; un remboursement retire de nouveau le certificat.
- Un frais actif du type exigé, applicable à l’élève mais pas encore appliqué, est considéré comme dû.
- Une créance annulée ou exonérée ne bloque pas, ni un type exigé pour lequel aucun frais ne concerne l’élève.
- Sans la fonctionnalité de licence `TUITION`, aucun frais n’est exigé.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/enrollment-certificate`

Permission : `can_enrollment_certificate_read` ou `can_enrollment_certificate_send`. Mêmes licences que le téléchargement. Indique si le certificat peut être délivré, sans révéler de montant :

```json
{ "available": false, "reason": "REQUIRED_FEES_UNPAID", "unpaidFeeTypes": ["Inscription"] }
```

`reason` vaut `null`, `REQUIRED_FEES_UNPAID` ou `ENROLLMENT_NOT_ACTIVE`. `404` : établissement, année, élève ou inscription introuvable.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/enrollment-certificate/pdf`

Permission : `can_enrollment_certificate_read`. Licences : `STUDENT_RECORDS` et `SCHOOL_MANAGEMENT`. Aucun corps ni paramètre.

Réponse `200 OK` : contenu binaire `application/pdf` d'une page A4, nommé `certificat-scolarite-<matricule>-<annee>.pdf`, avec `Cache-Control: no-store`.

Le PDF contient le nom et le code de l'établissement, le nom et le prénom de l'élève, sa date de naissance, son matricule, sa classe, sa salle, l'année scolaire et un emplacement vide pour la signature et le cachet. Une date de naissance ou une salle inconnue est imprimée « Non renseignée ». Ce PDF téléchargé ne porte ni ville ni date d'édition : la mention « Fait le … à … » est réservée au certificat envoyé par e-mail.

- L'élève doit avoir une inscription active dans l'année indiquée.
- Une année terminée est attestée au passé (« a été inscrit(e) »). Une année désactivée renvoie `404`.
- Un élève archivé peut encore obtenir son certificat.

| Erreur | Cause |
|---|---|
| `404` | Établissement, année, élève ou inscription introuvable |
| `409`, `code: "ENROLLMENT_NOT_ACTIVE"` | L'inscription de cette année a été annulée |
| `409`, `code: "REQUIRED_FEES_UNPAID"` | Frais exigés non soldés ; `unpaidFeeTypes` donne leurs libellés |
| `500` | Échec de génération du PDF |

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/enrollment-certificate/email`

Permission : `can_enrollment_certificate_send`. Mêmes licences que le téléchargement.

Le corps est facultatif. Sans corps, ou avec une liste vide, le certificat part à **tous les tuteurs liés** à l'élève. Pour choisir les destinataires (20 maximum) :

```json
{ "guardianIds": ["55555555-5555-4555-8555-555555555555"] }
```

Les identifiants viennent de `GET .../students/{studentId}/guardians`. Il n'est pas possible d'envoyer le certificat à une adresse libre. Chaque tuteur reçoit un message séparé, avec le PDF en pièce jointe.

Le PDF envoyé porte en plus la mention « Fait le 12 décembre 2026 à Douala ». La date est celle du jour dans le fuseau de l'établissement ; la ville est le champ `city` de l'établissement. Tant que la ville n'est pas renseignée, la mention se limite à « Fait le 12 décembre 2026 » et l'envoi reste possible.

À l'emplacement de la signature, le PDF envoyé porte les **initiales de l'administrateur** de l'établissement (« Jean-Marc Ngo » : « J.M.N. »). S'il y a plusieurs administrateurs actifs, c'est le plus ancien. Sans administrateur, l'emplacement « (signature et cachet) » reste vide. Ces initiales ne sont pas une signature électronique certifiée. Le PDF téléchargé garde toujours l'emplacement vide, pour une signature manuscrite.

Réponse `200 OK` si au moins un message est parti :

```json
{
  "deliveries": [
    { "guardianId": "55555555-5555-4555-8555-555555555555", "status": "SENT" },
    { "guardianId": "66666666-6666-4666-8666-666666666666", "status": "NO_EMAIL" }
  ]
}
```

| `status` | Signification |
|---|---|
| `SENT` | Message accepté par le serveur d'envoi ; la réception n'est pas garantie |
| `FAILED` | Envoi refusé ; réessayer pour ce seul tuteur |
| `NO_EMAIL` | Le tuteur n'a pas d'adresse ; la renseigner avec le `PATCH` du tuteur |

| Erreur | Cause |
|---|---|
| `400` | Identifiant invalide ou liste trop longue |
| `404` | Ressource introuvable, élève archivé ou tuteur non lié à cet élève |
| `409`, `code: "GUARDIAN_EMAIL_MISSING"` | Aucun tuteur choisi n'a d'adresse, ou l'élève n'a pas de tuteur |
| `409`, `code: "ENROLLMENT_NOT_ACTIVE"` | L'inscription de cette année a été annulée |
| `409`, `code: "REQUIRED_FEES_UNPAID"` | Frais exigés non soldés ; `unpaidFeeTypes` donne leurs libellés |
| `502` | Aucun message n'a pu partir ; réessayer plus tard |

L'envoi est synchrone : désactiver le bouton pendant l'appel, car chaque nouvel appel renvoie un message.

## Parents et tuteurs

Toute personne peut être tuteur, sans condition de parenté ni restriction de rôle : nouveau contact, tuteur existant, membre du personnel ou administrateur d’établissement. Un tuteur peut être lié à plusieurs élèves, y compris dans plusieurs établissements. L’adresse e-mail permet de retrouver une fiche tuteur ou un compte existant. Ce compte est réutilisé et reçoit le rôle `PARENT` en complément de ses rôles actuels, sans changement de mot de passe ni nouvelle invitation. Ses éventuels états désactivé ou verrouillé sont conservés. Si aucun compte n’existe, une invitation à usage unique valable 48 heures permet de créer l’accès. Le tuteur se connecte par `POST /api/v1/login` avec ses identifiants existants ou ceux choisis lors de l’activation. Un lien retiré supprime uniquement l’accès à l’élève concerné.

### `GET /api/v1/establishments/{establishmentId}/students/{studentId}/guardians`

Requiert `can_guardian_read`. Retourne les tuteurs actifs associés à l’élève, dans le périmètre de l’établissement. `email` vaut `null` pour un tuteur importé sans adresse. `accountActive` vaut `false` tant que le tuteur n’a pas activé son accès ; toutes les réponses décrivant un tuteur le contiennent.

```json
[
	{
		"id": "<uuid-tuteur>",
		"firstName": "Grace",
		"lastName": "Hopper",
		"email": "grace@example.org"
	}
]
```

### `POST /api/v1/establishments/{establishmentId}/students/{studentId}/guardians`

Requiert un JWT et `can_guardian_link`. Les paramètres de chemin `establishmentId` et `studentId` sont des UUID ; l’élève doit appartenir à l’établissement accessible à l’appelant. Le rôle de la personne désignée comme tuteur n’impose aucune restriction. Le lien n’accorde aucun droit de gestion sur l’établissement.

Le corps JSON contient `firstName` et `lastName` (obligatoires, non vides, 100 caractères maximum) et `email` (adresse valide, 254 caractères maximum), facultatif si `phone` est un numéro de mobile valide. Sans e-mail, un numéro qui ouvre déjà un compte désigne le même parent (`ACCESS_ALREADY_ACTIVE`) ; sinon la fiche est créée sans accès (`NO_PORTAL_ACCESS`), à ouvrir avec `POST .../guardians/{guardianId}/phone-access`. L’e-mail est normalisé en minuscules après retrait des espaces périphériques. Les noms servent à créer la fiche ; une fiche existante est réutilisée sans être renommée. Si un compte existe déjà pour ce login, il est rattaché à la fiche tuteur et conserve son identité, ses rôles et son mot de passe. Si aucun compte n’existe, un courriel d’invitation est envoyé.

```json
{
	"firstName": "Grace",
	"lastName": "Hopper",
	"email": "grace@example.org"
}
```

Réponse `201 Created` : `guardian` identifie le tuteur et `accessStatus` vaut `INVITATION_SENT` pour une invitation ou `ACCESS_ALREADY_ACTIVE` pour un compte réutilisé. Exemple pour un administrateur déjà inscrit :

```json
{
	"guardian": {
		"id": "<uuid-tuteur>",
		"firstName": "Grace",
		"lastName": "Hopper",
		"email": "grace@example.org"
	},
	"accessStatus": "ACCESS_ALREADY_ACTIVE"
}
```

Un compte existant ne constitue pas à lui seul un conflit. Un lien déjà présent, un conflit d’unicité ou une adresse réattribuée dont la fiche tuteur appartient encore à un autre compte renvoie `409 Conflict` ; une fiche élève absente, archivée, un tuteur désactivé ou un établissement hors périmètre renvoie `404 Not Found`. Corps invalide : `400 Bad Request` ; JWT absent/invalide/expiré : `401 Unauthorized` ; permission ou périmètre de gestion refusé : `403 Forbidden`. Pour un compte qui vient de recevoir `PARENT`, se reconnecter ou renouveler les jetons afin d’obtenir `can_guardian_read_children`.

### `PATCH /api/v1/establishments/{establishmentId}/students/{studentId}/guardians/{guardianId}`

Modifie partiellement l’identité et les coordonnées d’un tuteur lié à l’élève. Requiert `can_guardian_update` et un élève actif de l’établissement accessible. Au moins un champ non nul est obligatoire ; un champ absent ou `null` conserve sa valeur.

| Champ | Portée | Règles |
| --- | --- | --- |
| `firstName`, `lastName` | Tous les enfants du tuteur | 1 à 100 caractères, non blancs |
| `email` | Tous les enfants du tuteur | Adresse valide, 254 caractères maximum, normalisée en minuscules ; ne peut pas être effacée |
| `phone`, `postalAddress` | Cet élève uniquement | 40 et 254 caractères maximum ; une valeur vide ou blanche efface le champ |
| `relationship` | Cet élève uniquement | `FATHER`, `MOTHER`, `UNCLE`, `AUNT`, `SIBLING` ou `OTHER` ; le `PUT` permet de l’effacer |

```json
{"firstName":"Grace","lastName":"Hopper","email":"grace.hopper@example.org","phone":"+237 600 000 000","relationship":"MOTHER"}
```

Un nouvel e-mail annule les invitations déjà envoyées et en adresse une nouvelle, valable 48 heures. C’est aussi le moyen de donner accès au portail à un tuteur importé sans adresse. Renvoyer l’adresse inchangée ne déclenche aucun envoi.

Réponse `200 OK` : `{id, firstName, lastName, email, phone, postalAddress, relationship, accountActive}`. Erreurs : `400` corps invalide ou sans modification ; `401` ; `403` permission ou périmètre refusé ; `404` établissement, élève ou lien absent ; `409` avec un `code`, sans aucune modification :

- `GUARDIAN_EMAIL_LOCKED` : le tuteur possède un compte, son e-mail est son identifiant de connexion.
- `GUARDIAN_EMAIL_IN_USE` : l’adresse appartient déjà à un autre tuteur ou compte. Retirer ce tuteur puis ajouter l’autre personne.
- `GUARDIAN_SHARED` : le tuteur a aussi un enfant dans un autre établissement ; son nom et son e-mail ne sont pas modifiables, ses coordonnées pour cet élève le restent.

Pour remplacer un tuteur par une autre personne, utiliser `DELETE` puis `POST`, et non un renommage : la fiche est commune à tous ses enfants.

### `POST /api/v1/establishments/{establishmentId}/students/{studentId}/guardians/{guardianId}/invitation`

Renvoie l’e-mail d’activation d’un tuteur sans compte, par exemple après expiration. Requiert `can_guardian_link`. Aucun corps. Les liens précédents deviennent inutilisables ; le nouveau est valable 48 heures. Réponse `200 OK` au format du `POST` de rattachement : `accessStatus` vaut `INVITATION_SENT`, ou `ACCESS_ALREADY_ACTIVE` si un compte existait à cette adresse et vient d’être rattaché, sans e-mail. `404` si le lien est absent ou hors périmètre ; `409` avec `code` `GUARDIAN_ACCESS_ACTIVE` (compte déjà activé), `GUARDIAN_EMAIL_MISSING` ou `GUARDIAN_EMAIL_IN_USE` ; `503` avec `code: INVITATION_NOT_SENT` si l’envoi échoue, le lien précédent restant alors valable. Ce code accompagne aussi un rattachement ou un changement d’e-mail dont l’invitation n’est pas partie : la modification est enregistrée, l’invitation est à renvoyer.

### `DELETE /api/v1/establishments/{establishmentId}/students/{studentId}/guardians/{guardianId}`

Requiert `can_guardian_unlink`. Supprime le lien uniquement entre cet élève et ce tuteur. Réponse `204 No Content`; lien absent ou élève hors périmètre : `404 Not Found`.

### `POST /api/v1/guardians/invitations/accept`

Accessible sans authentification. Le jeton provient du fragment de l’URL reçue par courriel; il est stocké sous forme hachée, valable 48 heures et à usage unique.

```json
{
	"token": "<jeton-invitation>",
	"password": "<mot-de-passe-de-12-caracteres-minimum>"
}
```

Le mot de passe doit comporter au moins 12 caractères et ne pas dépasser 72 octets UTF-8. Réponse `204 No Content`; jeton invalide, expiré ou déjà utilisé : `401 Unauthorized`; compte existant pour cette adresse : `409 Conflict`.

### `GET /api/v1/guardians/me/children`

Requiert la permission `can_guardian_read_children`, attribuée au rôle `PARENT`, y compris lorsqu’il complète un rôle de personnel ou d’administrateur. Retourne uniquement les élèves actifs liés au compte parent ainsi que les établissements actifs correspondants. La fiche tuteur est résolue par l’identifiant du compte authentifié : un changement de login du personnel ne fait pas perdre les liens existants. Aucun identifiant d’élève fourni par le client ne peut élargir ce périmètre.

```json
[
	{
		"id": "<uuid-eleve>",
		"establishmentId": "<uuid-etablissement>",
		"studentNumber": "STU-00000001",
		"firstName": "Ada",
		"lastName": "Lovelace"
	}
]
```

Un utilisateur authentifié sans la permission reçoit `403 Forbidden`.

### Justifications d’absence reçues des familles

Base : `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/absence-justifications`. Permission `can_attendance_write` et licence `ATTENDANCE` : une pièce peut être médicale, seuls les employés qui font l’appel la consultent.

- `GET ?status=&page=0&size=10` — page de demandes, en attente d’abord ; mêmes champs que pour le parent, plus `studentId`, `studentName`, `submittedBy`, `reviewedBy`.
- `GET /{justificationId}/document` — pièce jointe, toujours en téléchargement.
- `POST /{justificationId}/review` — `{"accepted": true}` ou `{"accepted": false, "comment": "…"}` (commentaire obligatoire pour un refus, 500 caractères). L’acceptation passe à `absenceJustified: true` les absences déjà pointées de la période ; une absence pointée ensuite dans cette période l’est à la saisie. Une décision est définitive : `409` `ALREADY_REVIEWED`.

### Portail parent par enfant

Toutes les routes ci-dessous requièrent `can_guardian_read_children`. Chaque requête vérifie que le compte authentifié a toujours un lien actif avec l’élève, que l’élève et l’établissement sont actifs et que l’inscription correspond à l’année demandée. Le portail exige une licence active avec `PARENT_PORTAL`; les appels financiers requièrent également `TUITION` et les présences `ATTENDANCE`. Les montants sont totalisés séparément par devise.

- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/summary` — identité scolaire, établissement, année, classe et soldes par devise (`amountBilled`, `amountPaid`, `balance`).
- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/tuition-fees` — créances de l’enfant pour l’année avec paiements et soldes, sans identité ou audit interne.
- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/tuition-fees/{chargeId}/payments?from=YYYY-MM-DD&to=YYYY-MM-DD` — paiements d’une créance; dates inclusives, plage limitée à 366 jours.
- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/attendance?from=YYYY-MM-DD&to=YYYY-MM-DD` — pointages d’inscriptions, plage inclusive maximale de 366 jours.
- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/tuition-fees/{chargeId}/payments/search?from=YYYY-MM-DD&to=YYYY-MM-DD` — mêmes paiements, paginés : `page` (défaut 0) et `size` (défaut 10, de 1 à 100).
- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/attendance/search?from=YYYY-MM-DD&to=YYYY-MM-DD` — mêmes pointages, paginés, du plus récent au plus ancien : `page` (défaut 0) et `size` (défaut 10, de 1 à 100).
- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/timetable?date=YYYY-MM-DD` — semaine de cours (lundi à dimanche) de la salle de l’enfant : `startsOn`, `endsOn`, `classroomName` (`null` et aucun cours sans salle attribuée), `days` avec `date`, `withinAcademicYear`, `nonWorkingDay` et `lessons` (`startTime`, `endTime`, `subjectName`, `teacherName`, `roomCode`). Sans `date`, la semaine en cours, ramenée dans l’année ; une date hors de l’année renvoie `400`. Exige le module `TIMETABLE` et une inscription active.
- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/payments/{paymentId}/receipt/pdf` — reçu PDF d’un paiement de l’enfant, identique à celui de l’école. Exige `TUITION`. Le paiement d’un autre élève renvoie `404`.
- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/enrollment-certificate` — disponibilité du certificat : `available`, `reason`, `unpaidFeeTypes`, comme pour l’école.
- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/enrollment-certificate/pdf` — certificat de scolarité PDF portant les initiales de l’école, comme la version envoyée par e-mail. `409` avec `code` `ENROLLMENT_NOT_ACTIVE` ou `REQUIRED_FEES_UNPAID` s’il ne peut pas être délivré. Exige `STUDENT_RECORDS`.
- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/absence-justifications` — justifications envoyées, de la plus récente à la plus ancienne : `id`, `startsOn`, `endsOn`, `reason`, `status` (`PENDING`, `ACCEPTED`, `REJECTED`), `fileName` (`null` sans pièce), `submittedAt`, `reviewedAt`, `reviewComment`. Exige le module `ATTENDANCE`.
- `POST /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/absence-justifications` (`can_guardian_absence_write`) — formulaire `multipart/form-data` : `startsOn`, `endsOn`, `reason` (1 à 1 000 caractères) et `file` facultatif (PDF, PNG, JPEG ou WebP, 10 Mo). Période de 90 jours au plus, dans l’année, passée ou future ; inscription active. `201`, `400` (`INVALID_DOCUMENT` pour la pièce) ou `409` `OVERLAPPING_REQUEST` si une demande en attente ou acceptée touche ces dates.
- `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/absence-justifications/{justificationId}/document` — pièce jointe.
- `DELETE /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/absence-justifications/{justificationId}` (`can_guardian_absence_write`) — retire une demande en attente et sa pièce : `204`, ou `409` `ALREADY_REVIEWED`.

Les frais exposent aussi `overdueBalance` et `nextDueDate`, et chaque paiement `reversedAmount`.

Les réponses de présence exposent seulement `parentComment` comme commentaire destiné à la famille. Le commentaire interne, `createdBy` et `updatedBy` ne sont jamais retournés. Une relation absente, inactive ou hors périmètre renvoie `404`; permission/licence refusée `403`; période invalide `400`.

## Contenus pédagogiques et pièces jointes

Les contenus appartiennent obligatoirement à une classe d’une année scolaire et à une matière de cette classe, et sont de type `LESSON` ou `ASSIGNMENT`. Leur état suit `DRAFT -> PUBLISHED -> ARCHIVED`; seule une ressource publiée est consultable par un parent. `subjectId` est obligatoire et doit désigner une affectation active de matière à la classe ciblée dans le même établissement. Les leçons n’acceptent pas de date limite. Le personnel doit disposer des permissions `can_learning_content_read`, `can_learning_content_create`, `can_learning_content_update`, `can_learning_content_publish` ou `can_learning_content_archive` selon l’action. L’établissement doit avoir la fonctionnalité `LEARNING_CONTENT` active.

Base des routes staff : `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/learning-content`.

- `GET` — liste paginée; filtres facultatifs `type`, `page` (défaut 0), `size` (défaut 20, maximum 100). Requiert `can_learning_content_read`.
- `POST` — crée un brouillon avec `type`, `title` et `subjectId` obligatoires ; `description`, `body` et `dueDate` sont facultatifs selon les règles ci-dessus. Requiert `can_learning_content_create`; réponse `201 Created`.
- `GET /{contentId}` — détail non archivé, brouillon inclus. Requiert `can_learning_content_read`.
- `PUT /{contentId}` — remplace les champs éditables d’un contenu non archivé ; `subjectId` doit toujours être fourni et son affectation à la classe est revérifiée. Son type et sa classe ne peuvent pas changer. Requiert `can_learning_content_update`.
- `POST /{contentId}/publish` — publie un brouillon après vérification de son rattachement à la matière et à la classe ; si la matière a été retirée de la classe, publication refusée avec `400`. Requiert `can_learning_content_publish`.
- `POST /{contentId}/archive` — archive un contenu sans supprimer l’historique. Requiert `can_learning_content_archive`.
- `POST /{contentId}/attachments` (`multipart/form-data`, champ `file`) — ajoute une pièce jointe uniquement à un brouillon. Requiert `can_learning_content_update`; réponse `201 Created`.
- `GET /{contentId}/attachments` — liste les métadonnées sans clé de stockage. Requiert `can_learning_content_read`.
- `GET /{contentId}/attachments/{attachmentId}` — téléchargement privé autorisé après vérification du périmètre contenu/classe. Requiert `can_learning_content_read`.

### Rattachement obligatoire des cours et devoirs

Les routes existantes de création (`POST` sur la base ci-dessus), de modification (`PUT` avec `/{contentId}`) et de publication (`POST` avec `/{contentId}/publish`) sont conservées. Les paramètres de chemin `establishmentId`, `academicYearId`, `schoolClassId` et, le cas échéant, `contentId` sont des UUID obligatoires. L’année et la classe doivent être actives et appartenir au même établissement autorisé. Le contenu doit appartenir exactement à cette classe et cette année ; une autre URL ne permet pas de le déplacer.

À la création comme au remplacement par `PUT`, le corps JSON contient `type` (`LESSON` ou `ASSIGNMENT`), `title` (non vide, 160 caractères maximum) et `subjectId` (UUID non nul d’une matière affectée à cette classe). `description` (2 000 caractères maximum), `body` (100 000 caractères maximum) et `dueDate` (date ISO, autorisée uniquement pour un devoir) restent facultatifs. Exemple de devoir :

```json
{
	"type": "ASSIGNMENT",
	"title": "Exercices sur les fractions",
	"subjectId": "44444444-4444-4444-8444-444444444444",
	"description": "Exercices 1 à 5",
	"dueDate": "2026-11-02"
}
```

La classe est transmise dans l’URL, pas dans le corps. Pour sélectionner une matière valide, utiliser `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/subjects` avec `can_class_subject_read`. La publication ne prend ni corps ni paramètre de requête et réévalue l’affectation de la matière.

Les réponses `201 Created` (création) ou `200 OK` (modification/publication) sont des `LearningContentResponse` avec notamment `schoolClassId` et `subjectId` non nuls. Une modification replace le contenu en `DRAFT` ; une publication réussie le passe en `PUBLISHED`.

Sécurité et erreurs : JWT Bearer requis (`401` si absent, invalide ou expiré) ; permission de l’action et périmètre/licence requis (`403` si refusés). Une matière absente, nulle, inconnue, d’un autre établissement ou non affectée à la classe renvoie `400 Bad Request`, ainsi qu’un UUID mal formé ou un corps invalide. Classe, année ou contenu absent, archivé ou dans un autre périmètre : `404 Not Found`. Publication d’un contenu qui n’est pas un brouillon ou conflit d’intégrité : `409 Conflict`. Ces règles s’appliquent aux deux types de contenu.

Les uploads acceptent PDF, PNG, JPG/JPEG, WEBP, TXT, DOCX et PPTX uniquement avec leur type MIME autorisé correspondant. La limite par défaut est 10 MiB (`LEARNING_MAX_FILE_SIZE_BYTES` et `spring.servlet.multipart.max-file-size`), stockée hors du webroot dans `${LEARNING_STORAGE_ROOT}` ou le dossier temporaire privé par défaut. Le serveur crée une clé UUID; aucun chemin disque n’est renvoyé. Une pièce jointe n’est pas supprimable séparément; archiver le contenu masque ses pièces jointes aux parents.

Base des routes parent : `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/learning-content`.

- `GET` — liste paginée des seuls contenus `PUBLISHED` de la classe où l’enfant est inscrit; accepte `type`, `page`, `size`.
- `GET /{contentId}` — détail publié uniquement.
- `GET /{contentId}/attachments` et `GET /{contentId}/attachments/{attachmentId}` — métadonnées/téléchargement des pièces jointes du contenu publié.

Les routes parent réutilisent `can_guardian_read_children` et réévaluent le lien parent/enfant et l’inscription à chaque accès. Un brouillon, contenu archivé, pièce jointe liée à un autre contenu ou objet hors classe est masqué par `404`. Upload invalide, taille dépassée, média interdit ou plage de pagination invalide : `400`; transition d’état incompatible : `409`. L’inscription de l’enfant pour l’année doit être active : après son annulation, la liste, le détail, les pièces jointes et leur téléchargement renvoient `404`, comme sans inscription. Frais, paiements et présences restent consultables.

## Licences plateforme

L’établissement est le titulaire du droit d’accès, conformément au modèle SaaS du README. Aucun prix, quota ou essai n’est fixé par cette tranche. Une offre contient un ensemble de capacités (`SCHOOL_MANAGEMENT`, `STUDENT_RECORDS`, `PARENT_PORTAL`, `TUITION`, `ATTENDANCE`, `LEARNING_CONTENT`, `MULTI_CAMPUS`). Une licence possède une période `[validFrom, validUntil)` (fin facultative) et peut être suspendue. L’état retourné est `UPCOMING`, `ACTIVE`, `EXPIRED` ou `SUSPENDED`. Les événements d’attribution, remplacement, suspension et réactivation sont audités.

La baseline V1 crée l’offre de référence `LEGACY_FULL_ACCESS`, sans établissement ni licence de test préchargés. Les nouveaux établissements ne reçoivent pas de licence implicite : un administrateur plateforme doit en attribuer une. Les changements de licence verrouillent la ligne établissement et refusent les chevauchements avec une licence future; une licence antérieure chevauchante est terminée au début de sa remplaçante.

- `GET /api/v1/establishments/{establishmentId}/license` — `can_license_read`; établissement strictement limité au périmètre autorisé.
- `GET /api/v1/admin/license-offers` — `can_license_offer_read`; catalogue actif.
- `POST /api/v1/admin/license-offers` — `can_license_offer_create`; crée une offre (`code`, `name`, `features`), réponse `201 Created`.
- `POST /api/v1/admin/establishments/{establishmentId}/licenses` — `can_license_assign`; attribue/remplace une licence (`offerId`, `validFrom` facultatif, `validUntil` facultatif), réponse `201 Created`.
- `POST /api/v1/admin/establishments/{establishmentId}/licenses/{licenseId}/suspend` — `can_license_suspend`; suspend une licence active ou à venir.
- `POST /api/v1/admin/establishments/{establishmentId}/licenses/{licenseId}/reactivate` — `can_license_reactivate`; réactive une licence suspendue non expirée.
- `POST /api/v1/admin/establishments/{establishmentId}/licenses/{licenseId}/end` — `can_license_end`; termine immédiatement une licence en cours.
- `GET /api/v1/admin/establishments/{establishmentId}/licenses/{licenseId}/events` — `can_license_event_read`; historique d’audit.

Code d’offre ou période invalide : `400`; offre/établissement/licence absent : `404`; état incompatible, offre en doublon ou chevauchement non remplaçable : `409`; permission ou périmètre absent : `403`. Les contrôles d’entitlement sont appliqués côté services métier, en plus des permissions HTTP. Les routes d’authentification, de santé et d’administration de licences restent utilisables même lorsqu’une licence est suspendue/expirée.

## Personnel

Les routes de gestion du personnel requièrent `can_employee_create/read/update/delete/assign_roles` selon l’action et un établissement explicite dans le chemin. Un rattachement actif au contexte ou une habilitation PLATFORM est nécessaire ; cette habilitation ne remplace aucune permission.

### `POST /api/v1/establishments/{establishmentId}/employees`

Crée une fiche de personnel et envoie une invitation par courriel. L’attribution directe de `ESTABLISHMENT_ADMIN` requiert en plus `can_employee_assign_administrator`, mais le membre peut hériter de ce rôle si son poste le porte.

```json
{
	"firstName": "Alex",
	"lastName": "Exemple",
	"email": "alex@example.org",
	"positionId": "<uuid-poste>",
	"directRoleCodes": ["STAFF"]
}
```

L’établissement est déterminé par le poste. Réponse : `201 Created` avec `employeeId` et `status: "INVITATION_SENT"`. Si l’adresse possède déjà un compte, celui-ci est rattaché sans e-mail ni changement de mot de passe et `status` vaut `ACCESS_ALREADY_ACTIVE`. Le serveur attribue le matricule (`EMP-` suivi de huit chiffres), renvoyé par la fiche et jamais modifiable ; un `employeeNumber` envoyé par un ancien client est ignoré, et les matricules existants sont conservés. L’email est unique dans l’établissement, pas entre écoles : un doublon local renvoie `409 Conflict`.

Si l’e-mail échoue, `503` avec `code: INVITATION_NOT_SENT` : la fiche est enregistrée, il faut renvoyer l’invitation et non recréer l’employé.

**Droits transmis** (`403`, `code: PERMISSION_NOT_HELD`), hors périmètre plateforme et administrateur de l’école :

- placer une personne sur un poste portant `ESTABLISHMENT_ADMIN` ou un droit de gestion des accès (création et modification de rôles, de postes ou d’employés) exige de détenir ce droit ; les autres postes restent ouverts au gestionnaire du personnel ;
- changer son propre poste, ou l’e-mail d’un employé qui a déjà un compte, exige de détenir tous les droits concernés ;
- ajouter un droit à un rôle, ou un rôle à un poste, exige de détenir les droits ajoutés. Les droits déjà présents ne sont pas contrôlés.

Un droit suspendu par la coupure d’un module reste détenu.

### `POST /api/v1/employees/invitations/accept`

Accepte une invitation sans JWT. Le token reçu par courriel est à usage unique et expire après 48 heures. Le mot de passe doit contenir au moins 12 caractères et ne pas dépasser 72 octets UTF-8.

```json
{
	"token": "<token-reçu-par-courriel>",
	"password": "<mot-de-passe-choisi>"
}
```

Réponse : `204 No Content`. Un token invalide, expiré ou déjà utilisé renvoie `401 Unauthorized`. Si d’autres écoles ont aussi invité cette adresse, l’acceptation rattache tous ces emplois et leurs liens cessent de fonctionner.

### `POST /api/v1/establishments/{establishmentId}/employees/{employeeId}/invitation`

Renvoie l’invitation d’un employé actif sans compte, par exemple après expiration. Requiert `can_employee_create`. Aucun corps. Les liens précédents deviennent inutilisables une fois le nouveau envoyé. Réponse `200 OK` avec `employeeId` et `status` (`INVITATION_SENT`, ou `ACCESS_ALREADY_ACTIVE` si un compte existait et vient d’être rattaché). `409` si l’employé a déjà un compte ; `404` s’il est absent, désactivé ou hors périmètre ; `503` avec `code: INVITATION_NOT_SENT` si l’envoi échoue, le lien précédent restant alors valable.

### `POST /api/v1/establishments/{establishmentId}/employees/{employeeId}/reactivation`

Réactive un employé désactivé. Requiert `can_employee_delete`. Aucun corps. Son compte est rouvert avec les rôles de ses emplois actifs ; sans compte, une invitation est envoyée. Réponse `200 OK` avec la fiche. `409` s’il est déjà actif ; `404` si la fiche est hors périmètre, ou si son poste ou l’établissement est désactivé.

### `GET /api/v1/establishments/{establishmentId}/employees/me`

Retourne la fiche associée au compte connecté. Requiert `can_employee_read_self` et un rattachement actif au contexte demandé.

### `GET /api/v1/establishments/{establishmentId}/employees`

Requiert la permission de l’opération indiquée dans le tableau ci-dessous et le périmètre explicite de l’établissement. Retourne le personnel visible dans le périmètre de l’appelant : uniquement l’établissement indiqué dans le chemin, même pour un compte habilité plateforme.

### `GET /api/v1/establishments/{establishmentId}/employees/search`

Requiert `can_employee_read`, avec le même périmètre que la liste. Recherche paginée par le serveur : `search` (100 caractères au plus ; nom, prénom, matricule ou email, sans tenir compte de la casse ni des accents), `page` (défaut 0) et `size` (défaut 10, de 1 à 100). Réponse : `content` (mêmes fiches que la liste), `page`, `first`, `last`, `totalElements`, `totalPages`. Paramètre invalide : `400`.

### `GET /api/v1/establishments/{establishmentId}/employees/{employeeId}`

Retourne une fiche dans le périmètre de l’appelant. Une fiche hors périmètre est masquée par `404 Not Found`.

### `PATCH /api/v1/establishments/{establishmentId}/employees/{employeeId}`

Requiert la permission de l’opération indiquée dans le tableau ci-dessous et le périmètre explicite de l’établissement. Met à jour partiellement le prénom, le nom, l’email ou le poste avec `positionId`. Le nouveau poste doit appartenir au même établissement. Au moins un champ doit être fourni. L’email est également utilisé comme login; sa modification synchronise le compte de sécurité et un changement de poste recalcule ses rôles effectifs. Le rôle `PARENT`, les rôles plateforme, ceux des emplois actifs dans d’autres écoles et les liens tuteur/enfant sont conservés. Modifier l’email d’un employé pas encore inscrit annule son ancien lien et invite la nouvelle adresse.

```json
{
	"positionId": "<uuid-poste>"
}
```

Réponse `200 OK` avec la fiche à jour. Une fiche hors périmètre renvoie `404`; un email déjà utilisé dans l’établissement renvoie `409`, de même que le changement d’email d’un compte partagé avec un emploi actif d’une autre école, ou d’un compte portant aussi le rôle `PARENT` ou un rôle plateforme (`detail` : `Email is used by a guardian or platform account`). Les autres champs restent modifiables.

### `PUT /api/v1/establishments/{establishmentId}/employees/{employeeId}/roles`

Remplace les rôles directs du membre. Les valeurs acceptées pour les rôles directs restent `STAFF` et `ESTABLISHMENT_ADMIN`; les rôles effectifs incluent aussi les rôles personnalisés hérités du poste. Les rôles personnalisés se gèrent au niveau des postes, pas via cette route. Le rôle `PARENT`, ajouté par un rattachement comme tuteur, est conservé lors de la synchronisation des rôles du personnel ou du poste, comme les rôles plateforme et ceux des autres emplois actifs.

```json
{
	"roleCodes": ["STAFF"]
}
```

Réponse `200 OK` avec la fiche mise à jour. Les rôles inconnus ou le rôle `ADMIN` renvoient `400`; une cible hors périmètre renvoie `404`.

### `DELETE /api/v1/establishments/{establishmentId}/employees/{employeeId}`

Désactive le membre sans supprimer sa fiche. Le compte perd les rôles de cet emploi et ses refresh tokens sont révoqués. Il reste ouvert s’il porte un autre emploi actif, un rôle plateforme ou le rôle `PARENT` ; sinon il est fermé. Requiert `can_employee_delete` et le périmètre demandé.

Réponse `204 No Content`; une fiche hors périmètre renvoie `404`.

## SMTP

Les messages sont toujours envoyés par le serveur SMTP configuré. Configurer `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_AUTH`, `SMTP_STARTTLS`, `EMPLOYEE_INVITATION_FROM`, `EMPLOYEE_INVITATION_ACCEPT_URL`, `GUARDIAN_INVITATION_FROM` et `GUARDIAN_INVITATION_ACCEPT_URL` selon l’environnement. Les anciennes variables `STAFF_INVITATION_FROM` et `STAFF_INVITATION_ACCEPT_URL` restent acceptées en fallback. Les URL d’acceptation doivent pointer vers les écrans fournis par le client web; le dépôt actuel expose seulement l’API. Le token est placé dans le fragment de l’URL (`#token=...`) afin qu’il ne soit pas envoyé aux journaux HTTP du serveur frontal. Le client lit ce fragment puis appelle la route d’acceptation correspondante avec le token et le mot de passe choisi.

L’origine de ces liens se configure dans `src/main/resources/application.yaml`, sous `app.invitations.scheme` (`http` par défaut), `app.invitations.host` (`localhost`) et `app.invitations.port` (`4200`). Les variables `INVITATION_SCHEME`, `INVITATION_HOST` et `INVITATION_PORT` permettent de remplacer ces valeurs par environnement. L’hôte doit être renseigné sans protocole, port ni chemin ; le port est celui du client web, distinct de l’API et de SMTP. Par exemple, `https`, `ecole.example.org`, `443` donnent `https://ecole.example.org:443/accept-invitation#token=...` pour le personnel et le premier administrateur d’école, et `https://ecole.example.org:443/accept-guardian-invitation#token=...` pour les tuteurs. Une URL complète fournie par `EMPLOYEE_INVITATION_ACCEPT_URL` (prioritaire sur `STAFF_INVITATION_ACCEPT_URL`) ou `GUARDIAN_INVITATION_ACCEPT_URL` remplace entièrement cette construction.

## Santé de l’application

### `GET /actuator/health`

Retourne l’état de santé de l’application. Cette route est accessible sans authentification.

**Succès `200 OK`** (`application/json`) :

```json
{
	"status": "UP"
}
```

## Journal d’audit (V36)

Le serveur enregistre chaque `POST`, `PUT`, `PATCH` et `DELETE` de l’API qui atteint un point d’entrée, y compris refusé ou en échec, ainsi que les connexions : `LOGIN_SUCCEEDED`, `LOGIN_FAILED`, `LOGIN_BLOCKED`, `LOGOUT`. Le journal ne contient jamais de corps, de paramètre de requête, de jeton, de montant ni de donnée personnelle, hors le compte de l’acteur. L’identifiant saisi lors d’un échec de connexion n’est pas conservé. Aucune route ne modifie ni ne supprime un événement.

Les événements sont conservés 1 an, puis supprimés définitivement par une purge quotidienne. Réglages dans `application.yaml` :

| Propriété | Variable | Défaut | Rôle |
| --- | --- | --- | --- |
| `app.audit.retention` | `AUDIT_RETENTION` | `P1Y` | Conservation, en jours, mois ou années (`P90D`, `P18M`, `P2Y`). Une durée nulle, négative ou illisible empêche le démarrage. |
| `app.audit.purge-interval` | `AUDIT_PURGE_INTERVAL` | `PT24H` | Délai entre deux purges ; la première a lieu 5 minutes après le démarrage. |
| `app.audit.time-zone` | `AUDIT_TIME_ZONE` | `Africa/Douala` | Fuseau des filtres `from` et `to`, renvoyé dans `timeZone`. |

Ne sont pas journalisés : les lectures, `POST /api/v1/refresh`, les requêtes sans jeton valide et les routes inconnues. L’écriture se fait dans une transaction séparée ; si elle échoue, l’opération reste acquise et l’erreur est tracée dans les logs.

### `GET /api/v1/establishments/{establishmentId}/audit-events`

Requiert `can_audit_event_read`, l’accès à l’établissement et `SCHOOL_MANAGEMENT`.

### `GET /api/v1/admin/audit-events`

Requiert `can_platform_audit_event_read` et l’habilitation plateforme. Mêmes filtres, plus `establishmentId` facultatif. Les connexions, sans établissement, n’apparaissent qu’ici.

Paramètres facultatifs : `page` (défaut `0`), `size` (1 à 100, défaut `20`), `from` et `to` (jours `AAAA-MM-JJ` inclus, dans le fuseau du journal), `actor` (partie du nom de compte, insensible à la casse), `action` (code exact) et `outcome` (`SUCCESS`, `DENIED`, `FAILED`). Réponse `200 OK`, enveloppe paginée complétée par `timeZone` (par exemple `"Africa/Douala"`), du plus récent au plus ancien. `occurredAt` reste un instant UTC, à afficher dans ce fuseau. Chaque événement :

```json
{
  "id": "0b7e0c52-5c4e-4d0e-9a57-1a2f3b4c5d6e",
  "occurredAt": "2026-12-24T10:00:00Z",
  "establishmentId": "7d2f4a10-8c3b-4e55-b1a9-2c6d7e8f9a0b",
  "establishmentName": "École Démonstration",
  "actor": "directeur@example.test",
  "action": "STUDENT_UPDATE",
  "method": "PATCH",
  "route": "/api/v1/establishments/{establishmentId}/students/{studentId}",
  "resourceId": "11111111-1111-4111-8111-111111111111",
  "status": 200,
  "outcome": "SUCCESS",
  "requestId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
}
```

`action` est la première permission exigée, sans `can_` et en majuscules, sinon le nom de l’opération. `resourceId` est le dernier identifiant de la route, `null` pour une création. `DENIED` couvre les codes `401`, `403` et `429` ; `FAILED` les autres erreurs. `requestId` est aussi renvoyé dans l’en-tête `X-Request-Id` de la réponse. Erreurs : `400` filtre ou pagination invalide, `to` antérieur à `from` ; `403` permission, licence ou périmètre.

## Annonces et messagerie (V37)

Les routes de l’école exigent `SCHOOL_MANAGEMENT` et l’accès à l’établissement ; celles du tuteur exigent `PARENT_PORTAL` et un lien actif avec l’enfant. Aucun courriel ni SMS n’est envoyé. Les listes sont paginées (`page`, `size` de 1 à 100).

### Annonces

| Méthode et route | Permission | Réponse |
| --- | --- | --- |
| `GET /establishments/{establishmentId}/announcements` | `can_announcement_read` | `200` : Lister les annonces de l'école. |
| `POST /establishments/{establishmentId}/announcements` | `can_announcement_create` | `201` : Créer un brouillon d'annonce. |
| `PATCH /establishments/{establishmentId}/announcements/{announcementId}` | `can_announcement_update` | `200` : Modifier un brouillon. |
| `POST /establishments/{establishmentId}/announcements/{announcementId}/publish` | `can_announcement_publish` | `200` : Publier un brouillon. |
| `POST /establishments/{establishmentId}/announcements/{announcementId}/archive` | `can_announcement_archive` | `200` : Archiver une annonce. |
| `GET /me/announcements` | `can_communication_read_self` | `200` : Lire mes annonces. |
| `POST /me/announcements/{announcementId}/read` | `can_communication_read_self` | `204` : Marquer une annonce comme lue. |
| `GET /me/communication-summary` | `can_communication_read_self` | `200` : Compter mes éléments non lus. |

Création : `title` (160), `body` (5000), `audience` (`ALL`, `STAFF`, `GUARDIANS`), `schoolClassIds`, `academicYearId` et `expiresAt` futur facultatifs. Des classes exigent `academicYearId` et l’audience `GUARDIANS`. En modification, un champ omis ou `null` est conservé et `clearExpiresAt: true` retire la date de fin. Seul un brouillon se modifie ou se publie (`409 ANNOUNCEMENT_STATE_CONFLICT`).

Les destinataires sont recalculés à chaque lecture. Une personne à la fois parent et employée ne reçoit l’annonce qu’une fois. Une annonce expirée ou archivée disparaît. `recipientCount` et `readCount` comptent des comptes : une personne sans compte n’est pas comptée.

### Messagerie

| Méthode et route | Permission | Réponse |
| --- | --- | --- |
| `GET /establishments/{establishmentId}/conversations` | `can_conversation_read` | `200` : Lister les conversations. |
| `POST /establishments/{establishmentId}/conversations` | `can_conversation_create` | `201` : Ouvrir une conversation. |
| `GET /establishments/{establishmentId}/conversations/recipients` | `can_conversation_create` | `200` : Rechercher des destinataires. |
| `GET /establishments/{establishmentId}/conversations/{conversationId}/messages` | `can_conversation_read` | `200` : Lire les messages. |
| `POST /establishments/{establishmentId}/conversations/{conversationId}/messages` | `can_conversation_reply` | `201` : Répondre. |
| `POST /establishments/{establishmentId}/conversations/{conversationId}/read` | `can_conversation_read` | `204` : Marquer une conversation comme lue. |
| `POST /establishments/{establishmentId}/conversations/{conversationId}/close` | `can_conversation_close` | `200` : Fermer une conversation. |
| `GET /guardians/me/conversations` | `can_guardian_read_children` | `200` : Lister mes conversations de tuteur. |
| `POST /guardians/me/conversations` | `can_guardian_read_children` | `201` : Écrire à l'école. |
| `GET /guardians/me/conversations/{conversationId}/messages` | `can_guardian_read_children` | `200` : Lire les messages en tant que tuteur. |
| `POST /guardians/me/conversations/{conversationId}/messages` | `can_guardian_read_children` | `201` : Répondre à l'école. |
| `POST /guardians/me/conversations/{conversationId}/read` | `can_guardian_read_children` | `204` : Marquer comme lue en tant que tuteur. |

Ouverture par l’école : `{"kind":"SCHOOL_GUARDIAN","subject":"Absence","body":"Bonjour","studentId":"…","guardianId":"…"}` ou `{"kind":"INTERNAL","subject":"Conseil","body":"Bonjour","employeeIds":["…"]}`. Sujet : 160 caractères ; message : 4000 ; 50 participants au plus.

**Nouvel envoi sans doublon.** Les quatre `POST` qui créent une conversation ou un message acceptent `clientMessageId`, un UUID facultatif choisi par le client et unique par compte. Renvoyer le même identifiant avec le même contenu retourne `201` et l’enregistrement d’origine. Avec un autre contenu, ou pendant que le premier envoi se termine : `409 CLIENT_MESSAGE_ID_REUSED`. Une valeur qui n’est pas un UUID renvoie `400`.

La messagerie de l’école est réservée à ses employés actifs : un administrateur plateforme non membre reçoit `403`. Une conversation `SCHOOL_GUARDIAN` est partagée par les membres habilités. Une conversation `INTERNAL` n’existe que pour ses participants ; pour tout autre compte, même administrateur, elle renvoie `404`. Le retrait du lien tuteur coupe l’accès. Les non-lus sont propres à chaque compte et répondre vaut lecture.

## Cours à distance (V38)

| Méthode et route | Permission | Réponse |
| --- | --- | --- |
| `GET /establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions` | `can_remote_session_read` | `200` : Lister les séances à distance. |
| `POST /establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions` | `can_remote_session_create` | `201` : Planifier une séance. |
| `GET /establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions/{sessionId}` | `can_remote_session_read` | `200` : Lire une séance. |
| `PATCH /establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions/{sessionId}` | `can_remote_session_update` | `200` : Modifier une séance. |
| `POST /establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions/{sessionId}/cancel` | `can_remote_session_cancel` | `200` : Annuler une séance. |
| `GET /establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions/{sessionId}/participation` | `can_remote_session_read` | `200` : Lire la participation. |
| `PUT /establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions/{sessionId}/participation` | `can_remote_session_attendance_write` | `200` : Saisir la participation. |
| `GET /establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/remote-sessions` | `can_guardian_read_children` | `200` : Lister les séances de mon enfant. |

Le service ne crée pas de réunion : `meetingUrl` et `replayUrl` sont des liens `https` externes de 2000 caractères au plus, sans identifiants. La matière doit être affectée à la classe, l’enseignant être actif et la date appartenir à l’année (`400` sinon). Une classe ou un enseignant ne peut pas avoir deux séances qui se chevauchent (`409 REMOTE_SESSION_OVERLAP`).

`from` et `to` sont des jours inclus, au fuseau de l’école. **Tri** : avec `from` sans `to`, de la séance la plus proche à la plus lointaine ; sinon de la plus récente à la plus ancienne. La même règle vaut pour la vue du tuteur.

En modification, un champ omis ou `null` est conservé ; un texte vide efface `instructions` ou `replayUrl` ; la classe ne change pas. Une séance annulée ne se modifie plus. `notifyGuardians` (défaut `true`) est mémorisé : une annonce est publiée pour la classe à la création, au changement d’horaire, de durée ou de lien et à l’annulation, sans jamais contenir le lien.

Participation : `{"entries":[{"studentId":"…","status":"PRESENT"}]}`, dès le début de la séance (`409 REMOTE_SESSION_NOT_STARTED` avant). Les élèves absents du corps gardent leur état. Le tuteur ne voit les séances que si l’enfant a une inscription active ; `participationStatus` vaut `null` sans saisie.

## Comptes parents et admissions (V45 à V48, V51)

Un parent crée son compte, recherche une école, prépare le dossier de son enfant et l’envoie. **Il n’accède à l’école qu’après avoir accepté l’invitation** envoyée quand l’école a retenu la demande et que le premier frais requis est réglé, sauf si l’école choisit de ne pas attendre ce paiement.

### Création du compte (routes publiques)

| Méthode et route | Corps | Réponse |
| --- | --- | --- |
| `POST /parent-registrations` | `{"firstName":"Awa","lastName":"Exemple","email":"awa@example.org","phone":"+237 600000000"}` | `202`, identique que l’adresse soit connue ou non ; `400`, `429` (30 demandes par heure depuis une adresse IP, 200 au total), `503` (e-mail non envoyé, rien n’est enregistré). |
| `POST /parent-registrations/confirm` | `{"token":"…","password":"…"}` | `204` ; `400` mot de passe hors règles (12 caractères au moins, 72 octets au plus) ; `401` lien invalide, expiré ou utilisé. |

Depuis la V47, `phone` est obligatoire : 8 à 15 chiffres, `+`, espaces, points, tirets et parenthèses acceptés, 40 caractères au plus. Il est enregistré sur le compte du parent et n’est pas transmis aux écoles : chacune reçoit le `phone` de la demande.

Le lien `/register/confirm#token=…` est à usage unique et valable 24 heures. Le compte n’existe qu’après confirmation, avec le seul rôle `PARENT` et aucun établissement. Une adresse qui a déjà un compte reçoit un e-mail l’invitant à se connecter ; une adresse déjà invitée par une école est renvoyée vers cette invitation. Limites : trois messages par adresse et par heure, puis `app.admissions.max-registrations-per-hour` (200) pour toute la plateforme.

### Parcours du parent

Chaque route ne porte que sur les demandes du compte connecté (`404` pour celles des autres).

| Méthode et route | Permission | Effet |
| --- | --- | --- |
| `GET /parent/admission-schools` | `can_guardian_admission_read` | Page d’écoles qui reçoivent des demandes. Filtres `type` (cycle), `search` (nom ou ville), `page`, `size` (10 par défaut, 100 au plus). |
| `GET /parent/admission-schools/{schoolId}` | `can_guardian_admission_read` | École et dossier demandé ; `404` si elle ne reçoit pas de demandes. |
| `GET /parent/admission-requests` | `can_guardian_admission_read` | Page de ses demandes. |
| `GET /parent/admission-requests/{requestId}` | `can_guardian_admission_read` | Demande, dossier demandé et pièces envoyées. |
| `POST /parent/admission-requests` | `can_guardian_admission_write` | `201`, brouillon : `{"establishmentId":"…","details":{…}}`. |
| `PUT /parent/admission-requests/{requestId}` | `can_guardian_admission_write` | Remplace `details`. |
| `POST …/{requestId}/documents` | `can_guardian_admission_write` | `201`, multipart `documentTypeId` et `file`. |
| `GET …/{requestId}/documents/{documentId}` | `can_guardian_admission_read` | Fichier, toujours en pièce jointe. |
| `DELETE …/{requestId}/documents/{documentId}` | `can_guardian_admission_write` | `204`. |
| `POST …/{requestId}/submit` | `can_guardian_admission_write` | Envoie le dossier ; les pièces obligatoires sont exigées. |
| `POST …/{requestId}/withdraw` | `can_guardian_admission_write` | `204` ; les fichiers sont supprimés. |
| `POST …/{requestId}/invitation/accept` | `can_guardian_admission_write` | Rattache le parent à l’élève : seule étape qui ouvre l’accès à l’école. Renouveler ensuite la session. |

`details` : `childFirstName`, `childLastName`, `childDateOfBirth`, `requestedClassId` (une classe active de l’école), `relationship` (`FATHER`, `MOTHER`, `UNCLE`, `AUNT`, `SIBLING`, `OTHER`), `phone`, et `message` facultatif. Fichiers : PDF, PNG, JPEG ou WebP dont le contenu correspond au type, 10 Mo au plus, cinq par pièce.

`GET /parent/admission-schools/{schoolId}` et le détail d’une demande renvoient `classes` : `[{"id":"…","name":"Sixième","series":null}]`, les classes actives de l’école. L’école renvoie aussi `guardianPhone`, téléphone du compte connecté à proposer dans la demande (`null` pour un compte antérieur à la V47). La demande renvoie `requestedClassId` et `requestedLevel`, libellé de la classe au moment du choix. Depuis la V46, `requestedLevel` n’est plus accepté en entrée ; une ancienne demande en texte libre a `requestedClassId` à `null` et doit recevoir une classe avant son envoi.

### Côté école

| Méthode et route | Permission | Effet |
| --- | --- | --- |
| `GET /establishments/{establishmentId}/admission-settings` | `can_admission_read` | Dossier demandé. |
| `PUT /establishments/{establishmentId}/admission-settings` | `can_admission_settings_update` | Remplace le dossier : `{"open":true,"instructions":null,"documentTypes":[{"id":null,"label":"Acte de naissance","instructions":null,"required":true}]}`. |
| `GET /establishments/{establishmentId}/admissions` | `can_admission_read` | Page des demandes envoyées. Filtres `status`, `search` (enfant, parent, e-mail), `page`, `size`. |
| `GET …/admissions/{requestId}` | `can_admission_read` | Dossier complet. |
| `GET …/admissions/{requestId}/documents/{documentId}` | `can_admission_read` | Fichier (PDF ou image), en pièce jointe ; le client web l’affiche dans sa visionneuse. |
| `POST …/admissions/{requestId}/request-changes` | `can_admission_review` | `{"message":"…"}` : rend le dossier au parent. |
| `POST …/admissions/{requestId}/reject` | `can_admission_review` | `{"message":"…"}` : motif obligatoire. |
| `POST …/admissions/{requestId}/accept` | `can_admission_review` et `can_student_create` | `{"paymentRequired":true}` (obligatoire, sinon `400`). Crée la fiche élève. `true` : `AWAITING_PAYMENT` et e-mail annonçant le frais à régler, ou `INVITED` si aucun frais n’est requis. `false` : `INVITED` et invitation immédiate, par exemple si un reçu est joint au dossier ; le frais reste dû. |
| `POST …/admissions/{requestId}/invitation` | `can_admission_review` | `204` : renvoie l’invitation, ou l’envoie si le premier frais est réglé, exonéré ou retiré ; sinon `409 FIRST_FEE_UNPAID`. Avec `?paymentRequired=false` (défaut `true`), l’envoie sans attendre le paiement ; le frais reste dû. |
| `GET …/students/{studentId}/pending-admission` | `can_guardian_read` | `{"awaitingPayment":true,"guardianName":"Awa Exemple"}` : l’élève peut être inscrit sans tuteur, son parent sera invité après le paiement. |

Dans `documentTypes` (20 au plus), garder l’`id` d’une pièce conservée ; une pièce omise n’est plus demandée mais les fichiers reçus restent lisibles. Sans réglage, une école ne reçoit aucune demande. Au moins une classe active est exigée pour ouvrir les demandes (`CLASS_REQUIRED`). L’inscription en classe suit le parcours habituel, avec la classe demandée comme proposition.

**Premier frais requis (V48).** C’est le premier type de frais, selon son rang dans l’ordre de paiement, qui a un frais actif applicable à l’élève et à la classe demandée ; si l’ordre de paiement est activé, seuls les types bloquants comptent. Le type `AUTRES` est ignoré. Il est réglé quand son solde est nul ou, hors ordre de paiement en mode `FULL_PAYMENT`, quand la première tranche et celles déjà exigibles sont payées. Avec plusieurs années non terminées, le premier frais d’une seule suffit. L’invitation part après tout encaissement qui remplit cette condition (caisse, échéancier, inscription), en arrière-plan : le statut peut changer quelques secondes après la réponse du paiement. Si l’e-mail échoue, le paiement est conservé et la demande reste `AWAITING_PAYMENT` : l’école relance avec `POST …/invitation`. Une exonération n’envoie pas l’invitation d’elle-même.

Le détail d’une demande renvoie `requiredFees` (pour l’école : aux états `SUBMITTED`, `AWAITING_PAYMENT`, `INVITED` et `JOINED` ; pour le parent : seulement `AWAITING_PAYMENT`) : `[{"academicYearId":"…","academicYearName":"2026-2027","feeTypeId":"…","feeTypeName":"Préinscription","name":"Préinscription","amount":10000,"balance":10000,"currency":"XAF","enrollmentRequired":false,"settled":false}]`. `enrollmentRequired` : le frais se règle pendant l’inscription en classe.

États : `DRAFT` → `SUBMITTED` → `CHANGES_REQUESTED` (retour au parent), `REJECTED`, `AWAITING_PAYMENT` puis `INVITED`, ou directement `INVITED` ; enfin `INVITED` → `JOINED` ; `WITHDRAWN` après retrait. L’école ne voit ni les brouillons ni les demandes retirées. Chaque décision envoie un e-mail ; s’il échoue (`503`), la demande garde son état précédent.

Erreurs avec `code` : `400` `INVALID_REQUEST`, `INVALID_DOCUMENT`, `DOCUMENT_TYPE_UNKNOWN`, `FILE_REQUIRED`, `CLASS_REQUIRED` ; `409` `SCHOOL_CLOSED`, `TOO_MANY_REQUESTS` (20 demandes en cours), `DUPLICATE_REQUEST`, `STATUS_CHANGED`, `TOO_MANY_DOCUMENTS`, `STORAGE_LIMIT` (200 Mo de pièces par compte parent, toutes demandes comprises), `DOCUMENTS_MISSING`, `CLASS_UNAVAILABLE` (classe absente, archivée ou d’une autre école), `FIRST_FEE_UNPAID`.

## Modules par établissement (V44)

La plateforme active ou désactive des modules pour une ou plusieurs écoles. Ces routes exigent la permission **et** l’habilitation plateforme ; le rôle `ADMIN` reçoit les deux permissions, qui ne sont pas délégables à un rôle d’école.

| Méthode et route | Permission | Réponse |
| --- | --- | --- |
| `GET /admin/establishment-modules` | `can_establishment_module_read` | `200` : page d’écoles ouvertes, par nom, avec l’état de chaque module. Paramètres `search` (nom ou code, 100 caractères au plus), `page` (défaut 0), `size` (défaut 10, 100 au plus). |
| `PUT /admin/establishment-modules` | `can_establishment_module_update` | `204` : règle les modules cités pour toutes les écoles citées. |

```json
{"establishmentIds":["<uuid>","<uuid>"],"enabledModules":["TIMETABLE"],"disabledModules":["TUITION","REMOTE_SESSIONS"]}
```

`establishmentIds` : 1 à 200 écoles. Un module absent des deux listes ne change pas. L’opération est tout ou rien. Erreurs : `400` (aucune école, aucun module, module inconnu ou présent dans les deux listes), `403`, `404` (école inconnue ou fermée : rien n’est modifié).

Élément de `content` :

```json
{"establishmentId":"<uuid>","establishmentCode":"LYCEENORD","establishmentName":"Lycée Nord","modules":[{"module":"TUITION","enabled":false,"licensed":true}]}
```

`licensed` indique si l’offre de licence active inclut le module. Un module est utilisable s’il est `enabled` **et** `licensed` : l’activer n’étend jamais l’offre. Sans réglage, un module est actif.

| Module | Permissions retirées dans l’école | Fonctionnalité de licence |
| --- | --- | --- |
| `TUITION` | `can_tuition_*`, `can_payment_*` | `TUITION` |
| `STUDENT_REPORTS` | `can_student_report_*` (exige aussi `TUITION`) | `TUITION` |
| `ATTENDANCE` | `can_attendance_*` | `ATTENDANCE` |
| `TIMETABLE` | `can_timetable_*` | `SCHOOL_MANAGEMENT` |
| `GRADES` | `can_grade_*` | `STUDENT_RECORDS` |
| `EXAMS` | `can_exam_*` | `STUDENT_RECORDS` |
| `LEARNING_CONTENT` | `can_learning_content_*` | `LEARNING_CONTENT` |
| `REMOTE_SESSIONS` | `can_remote_session_*` | `LEARNING_CONTENT` |
| `COMMUNICATION` | `can_announcement_*`, `can_conversation_*` | `SCHOOL_MANAGEMENT` |
| `PARENT_PORTAL` | aucune : l’accès des tuteurs est refusé par le portail | `PARENT_PORTAL` |
| `MULTI_CAMPUS` | `can_campus_*` | `MULTI_CAMPUS` |
| `ADMISSIONS` | `can_admission_*` ; l’école quitte aussi la recherche des parents | `STUDENT_RECORDS` |
| `STUDENT_IMPORT` | `can_student_import` | `STUDENT_RECORDS` |

**Effets.** Les routes d’un module désactivé, lecture comprise, répondent `403` pour tous les comptes de l’école, plateforme comprise, dès la requête suivante. Le portail parent refuse aussi les rubriques concernées ; sans `TUITION`, le résumé de l’enfant renvoie `balances: []`. Aucune donnée n’est supprimée.

**Sans `TUITION`**, une inscription ne crée aucune créance, le certificat de scolarité n’exige aucun règlement, les rappels de paiement sont suspendus et l’annulation d’une inscription est refusée. Après réactivation, `POST …/tuition-fees/{feeId}/apply` crée les créances des élèves inscrits entre-temps.

## Administrateurs techniques (V54)

Un administrateur technique a les droits du super administrateur sur toute la plateforme, sauf inviter, désactiver ou réactiver un administrateur technique. Les routes protégées exigent la permission **et** l’habilitation plateforme.

| Méthode et route | Permission | Réponse |
| --- | --- | --- |
| `GET /admin/technical-admins` | `can_technical_admin_read` | `200` : liste complète, par nom. |
| `POST /admin/technical-admins` | `can_technical_admin_create` (`ADMIN` seul) | `201` : fiche créée et invitation envoyée par e-mail. |
| `POST /admin/technical-admins/{technicalAdminId}/invitation` | `can_technical_admin_create` (`ADMIN` seul) | `200` : nouveau lien, qui remplace le précédent. |
| `POST /admin/technical-admins/{technicalAdminId}/deactivation` | `can_technical_admin_update` (`ADMIN` seul) | `204` : accès coupé, sessions fermées, lien d’invitation inutilisable. |
| `POST /admin/technical-admins/{technicalAdminId}/reactivation` | `can_technical_admin_update` (`ADMIN` seul) | `204` : accès rétabli. |
| `POST /admin/technical-admins/invitations/accept` | Public | `204` : compte créé avec le mot de passe choisi. |

```json
{"firstName":"Awa Marie","lastName":"Ndiaye","email":"awa@example.org"}
```

Les trois champs sont obligatoires, 100 caractères au plus ; l’adresse devient l’identifiant de connexion. Réponse et élément de liste :

```json
{"id":"<uuid>","firstName":"Awa Marie","lastName":"Ndiaye","email":"awa@example.org","status":"INVITED","activated":false,"invitationExpiresAt":"2026-12-30T10:00:00Z","createdAt":"2026-12-28T10:00:00Z"}
```

`status` : `INVITED`, `ACTIVE` ou `DISABLED`. `activated` indique qu’un compte existe. `invitationExpiresAt` est nul après activation, ou si l’e-mail n’est jamais parti.

L’activation envoie `{"token":"…","password":"…"}` (12 caractères au moins, 72 octets au plus). Le lien est valable 48 heures et utilisable une fois : `400` pour un mot de passe hors règles, `401` pour un lien invalide, expiré, remplacé ou déjà utilisé.

Erreurs : `400`, `403`, `404`, `409` avec `code` (`EMAIL_ALREADY_USED` : l’adresse a déjà un compte ou une fiche ; `ALREADY_ACTIVATED` ; `INVALID_STATE`), `503` avec `code: INVITATION_NOT_SENT` : la fiche est enregistrée et un lien déjà reçu reste valable, il suffit de renvoyer l’invitation.

La désactivation retire le rôle. Si le compte en a d’autres (tuteur, personnel), il reste ouvert pour ceux-ci.

## Abonnements SaaS (V39)

Ces montants sont ceux dus à l’éditeur ; ils sont séparés des frais scolaires. Les routes `/admin` exigent aussi l’habilitation plateforme.

| Méthode et route | Permission | Réponse |
| --- | --- | --- |
| `GET /establishments/{establishmentId}/subscription` | `can_subscription_read` | `200` : Lire l'abonnement de l'école. |
| `GET /admin/subscriptions` | `can_subscription_read_all` | `200` : Lister les abonnements. |
| `POST /admin/establishments/{establishmentId}/subscriptions` | `can_subscription_create` | `201` : Créer un abonnement et sa première facture. |
| `POST /admin/subscriptions/{subscriptionId}/suspend` | `can_subscription_update` | `200` : Suspendre l'abonnement. |
| `POST /admin/subscriptions/{subscriptionId}/reactivate` | `can_subscription_update` | `200` : Lever une suspension manuelle de l'abonnement. |
| `POST /admin/subscriptions/{subscriptionId}/cancel` | `can_subscription_update` | `200` : Résilier l'abonnement. |
| `PUT /admin/subscriptions/{subscriptionId}/quotas` | `can_subscription_update` | `200` : Modifier les limites. Corps `{"maxActiveStudents":300,"maxStaff":40,"maxCampuses":null}` : entiers ≥ 0, `null` ou absent = illimité ; les trois valeurs sont remplacées. Une limite sous l’usage actuel est acceptée et ne bloque que les ajouts. `409 SUBSCRIPTION_STATE_CONFLICT` pour un abonnement résilié ou expiré. |
| `GET /admin/subscriptions/{subscriptionId}/invoices` | `can_subscription_read_all` | `200` : Lister les factures. |
| `POST /admin/subscriptions/{subscriptionId}/invoices` | `can_saas_invoice_create` | `201` : Émettre la facture suivante. |
| `GET /admin/subscriptions/{subscriptionId}/events` | `can_subscription_read_all` | `200` : Lire l'historique. |
| `POST /admin/invoices/{invoiceId}/payments` | `can_saas_payment_record` | `201` : Enregistrer un paiement manuel. En-tête `Idempotency-Key` obligatoire. |
| `POST /admin/invoices/{invoiceId}/cancel` | `can_saas_invoice_create` | `200` : Annuler une facture sans paiement. |
| `POST /admin/payments/{paymentId}/reversal` | `can_saas_payment_record` | `200` : Annuler un paiement. |

```json
{"offerId":"c51d6db7-309f-4e85-b884-000000000001","price":50000,"currency":"XAF","billingPeriod":"MONTHLY","startsOn":"2027-01-01","trialEndsOn":"2027-01-31","graceDays":7,"paymentTermDays":15,"maxActiveStudents":500,"maxStaff":null,"maxCampuses":null}
```

**Cycle.** `trialEndsOn` est le premier jour de la période payante. La première facture est émise à la création ; `dueOn` vaut l’émission ou le début de période, selon le plus tardif, plus `paymentTermDays`. Une facture entièrement payée donne `ACTIVE`. Après `dueOn` : `PAST_DUE` ; après `graceDays` jours de plus : `SUSPENDED`. Une période payée terminée sans facture suivante donne `EXPIRED`, que seul le règlement d’une nouvelle facture lève. Les transitions sont appliquées par une tâche planifiée et avant chaque écriture. Il n’y a aucun prélèvement automatique.

**Accès.** L’essai ou le paiement ouvre la licence de l’offre. Sans essai ni paiement, aucune licence n’est ouverte ; annuler le paiement qui l’avait ouverte la retire. Une suspension manuelle se lève par `/reactivate`, pas par un paiement ; `409 SUBSCRIPTION_PAYMENT_REQUIRED` si un impayé la maintient.

**Lecture seule.** En `SUSPENDED`, `CANCELLED` ou `EXPIRED`, toute écriture sous `/establishments/{establishmentId}/**` et l’envoi de messages par un tuteur renvoient `403 SUBSCRIPTION_READ_ONLY`. Restent permis : lectures, exports, connexion, routes `/admin`, fermeture et réouverture de l’école par la plateforme (`DELETE /establishments/{establishmentId}`, `POST …/reactivation`) et accusés de lecture (`POST …/conversations/{id}/read` côté école et tuteur, `POST /me/announcements/{id}/read`). Une école sans abonnement n’est pas concernée.

**Factures et paiements.** Rien n’est effacé. Un paiement supérieur au solde est refusé (`409 SUBSCRIPTION_OVERPAYMENT`), comme une date `paidOn` future (`400`). Une annulation reste visible avec son motif. Une facture portant un paiement effectif ne s’annule pas (`409 SUBSCRIPTION_INVOICE_PAID`) ; la période d’une facture annulée peut être facturée à nouveau.

**Idempotence des paiements.** `POST /admin/invoices/{invoiceId}/payments` exige l’en-tête `Idempotency-Key`, non vide et de 100 caractères maximum (`400` sinon), unique pour toute la plateforme. La même clé avec la même facture et les mêmes `amount`, `method`, `reference` et `paidOn` renvoie `201` avec l’état actuel de la facture, sans second paiement, même si la facture est déjà soldée. La même clé avec un contenu ou une facture différents renvoie `409 IDEMPOTENCY_KEY_REUSED`. Conserver la clé après une erreur réseau ; en générer une nouvelle pour chaque nouveau paiement, y compris après l’annulation du précédent.

**Quotas.** Une limite `null` est illimitée. Sont comptés : les élèves ayant une inscription active dans une année non terminée, les employés actifs et les campus actifs. Un dépassement renvoie `409` :

```json
{"status":409,"code":"SUBSCRIPTION_QUOTA_EXCEEDED","resource":"ACTIVE_STUDENTS","limit":500,"used":500}
```

`resource` vaut `ACTIVE_STUDENTS`, `STAFF` ou `CAMPUSES`. Contrôlés : inscription, invitation, acceptation et réactivation d’un employé, réouverture d’une école (refusée en entier) et création de campus. Un import trop grand n’enregistre rien et se termine avec `failureCode: QUOTA_EXCEEDED`.

## Logo, photo et vérification des documents (V58)

- `GET|PUT|DELETE /api/v1/establishments/{establishmentId}/logo` et `GET|PUT|DELETE /api/v1/establishments/{establishmentId}/students/{studentId}/photo` — image PNG ou JPEG, envoyée en `multipart/form-data` dans `file`, réduite à 600 px et débarrassée de ses métadonnées. `400` `INVALID_PICTURE`. Le logo figure sur les reçus, certificats et bulletins ; la photo reste réservée au personnel.
- `PUT /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollments/{enrollmentId}/repeating` — `{"repeating": true}` ; `null` si l’école ne sait pas. Imprimé sur le certificat et le bulletin.
- `GET /api/v1/document-verifications/{code}` — **route publique**, ouverte par le QR code. `type` (`PAYMENT_RECEIPT`, `ENROLLMENT_CERTIFICATE`, `REPORT_CARD`), `status` (`VALID`, `PARTIALLY_REVERSED`, `CANCELLED`), école, année, référence, nom de l’élève, objet, montants et date. L’état est relu à chaque appel : un paiement annulé, une inscription annulée ou un bulletin retiré devient `CANCELLED`. `404` si le code est inconnu.

L’adresse imprimée dans le QR code vient de `DOCUMENTS_CLIENT_URL` ; sans elle, de `INVITATION_SCHEME`, `INVITATION_HOST` et `INVITATION_PORT`.

## Notes et bulletins (V59)

Base : `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades`. Module `GRADES`, licence `STUDENT_RECORDS`.

**Calcul.** Barème 20 et moyenne de passage 10 par défaut, modifiables avec les mentions. Un coefficient non fixé compte pour 1. Une absence ou une note manquante est exclue ; un zéro doit être saisi. La moyenne de matière est arrondie à deux décimales avant pondération. Le classement se fait par salle et les ex æquo partagent leur rang (1, 1, 3). Un trimestre réunit des périodes du calendrier avec un poids.

**Droits.** Un enseignant saisit seulement les matières qui lui sont affectées dans la salle ; `can_grade_publish` lève cette limite.

- `GET|PUT /settings` — `scale`, `passingAverage`, `mentions`, `terms` ; la réponse ajoute les `periods` du calendrier.
- `GET|PUT /classes/{schoolClassId}/coefficients` — en écriture `{"coefficients": [{"subjectId": "<uuid>", "coefficient": 4}]}`.
- `GET /classrooms/{classroomId}/assessments?periodId=&subjectId=`, `POST` sur la même route, `PUT|DELETE /assessments/{assessmentId}`.
- `GET|PUT /assessments/{assessmentId}/scores` — `{"expectedVersion": 3, "scores": [{"studentId": "<uuid>", "score": 14.5, "absent": false}]}`. Seuls les élèves envoyés changent. `409` `SCORES_CHANGED` si la version a avancé.
- `GET /classrooms/{classroomId}/results/{scopeId}` — résultats calculés, ou contenu figé si `published`. `scopeId` est une période ou un trimestre.
- `PUT …/results/{scopeId}/council` — `{"entries": [{"studentId": "<uuid>", "appreciation": "…", "decision": "…"}]}`.
- `POST|DELETE …/results/{scopeId}/publication` — publier fige les bulletins, les ouvre aux parents et verrouille les notes (`409` `GRADES_PUBLISHED`) ; retirer les masque et rend le QR code `CANCELLED`. `409` `NOTHING_TO_PUBLISH` sans aucune note.
- `GET …/results/{scopeId}/students/{studentId}/pdf` — bulletin publié.

Parents (web et mobile) : `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/report-cards` renvoie `id`, `publishedAt` et `content` ; `/{reportCardId}/pdf` renvoie le document. Les notes non publiées n’y figurent jamais.

## Examens officiels (V60)

Base : `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions`. Module `EXAMS`, licence `STUDENT_RECORDS`. Gestion réservée au personnel : suivi interne, sans transmission à l’administration des examens. Le parent consulte le dossier de son enfant (voir plus bas).

- `GET|POST /`, `PUT|DELETE /{sessionId}` — `{"type": "BEPC", "name": "BEPC 2027", "registrationDeadline": "2027-01-31", "startsOn": "2027-06-01", "feeTypeId": null, "documents": [{"id": null, "label": "Acte de naissance"}]}`. Types : `CEP`, `BEPC`, `PROBATOIRE`, `BACCALAUREAT`, `GCE_ORDINARY`, `GCE_ADVANCED`. Conserver l’`id` des pièces déjà connues. `feeTypeId` (V63, facultatif) : type de frais actif de l’école suivi pour les candidats ; `null` ou absent = type système « Frais d’examen ». La réponse ajoute `feeTypeName` (`null` dans ce cas). Un type désactivé reste accepté s’il était déjà choisi. `PUT` remplace la valeur : la renvoyer pour la conserver. `409` : `FEE_TYPE_UNAVAILABLE` (type inconnu, désactivé ou d’une autre école), `NAME_TAKEN`, `DOCUMENT_RECEIVED`, `SESSION_HAS_CANDIDATES`.
- `GET /{sessionId}/eligible-students?schoolClassId=` puis `POST /{sessionId}/candidates` avec `{"studentIds": ["<uuid>"]}` — inscriptions actives seulement ; un élève déjà candidat est ignoré.
- `GET /{sessionId}/candidates` — identité relue dans la fiche élève, pièces reçues, dépôt, numéro, centre, série, résultat et `fees` : total des frais de l’année du type choisi pour la session (« Frais d’examen » par défaut), par devise. Deux sessions qui suivent le même type affichent le même total. `fees` vaut `null` sans `can_tuition_read`. Aucun montant n’est saisi ici : la facturation et l’encaissement restent dans les frais scolaires.
- `PUT|DELETE /{sessionId}/candidates/{candidateId}` — `result` : `PENDING`, `ADMITTED`, `FAILED`, `ABSENT` ; `mention` n’est gardée que pour un admis. `409` : `CANDIDATE_NUMBER_TAKEN`, `CANDIDATE_HAS_RESULT`.
- `GET /{sessionId}/candidates/export` — CSV UTF-8 séparé par des points-virgules.

Parents (web et mobile), en lecture seule : `GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/exams` (`can_guardian_read_children`), module `EXAMS`. Une entrée par session de l’année dont l’enfant est candidat ; liste vide sinon. Le résultat est visible dès que l’école le saisit.

```json
[{"id": "<uuid>", "type": "BEPC", "name": "BEPC 2027", "registrationDeadline": "2027-01-31", "startsOn": "2027-06-01",
  "documents": [{"label": "Acte de naissance", "received": true}, {"label": "Photos", "received": false}],
  "missingInformation": ["PLACE_OF_BIRTH"], "candidateNumber": null, "center": null, "series": null, "submittedOn": null,
  "result": "PENDING", "mention": null, "fees": [{"currency": "XAF", "billed": 5000, "paid": 0}]}]
```

- `missingInformation` : `DATE_OF_BIRTH`, `PLACE_OF_BIRTH`, `GENDER`, absents de la fiche élève.
- `result` : `PENDING`, `ADMITTED`, `FAILED`, `ABSENT`. `fees` vaut `null` si le module ou la licence `TUITION` manque, et `[]` si rien n’est facturé.
- Aucune donnée des autres candidats. `403` : permission, lien, portail, module ou licence insuffisants ; `404` : enfant, année ou inscription introuvable.

## SMS et connexion par téléphone (V61)

### Connexion des parents par SMS

Le parent saisit son numéro, reçoit un code à 6 chiffres et se connecte sans mot de passe. Les numéros camerounais à 9 chiffres (`6XXXXXXXX`) sont complétés par `+237` ; un numéro étranger s’écrit avec son indicatif.

- `GET /api/v1/login/methods` (public) — `{"phone": true}` si un service SMS est configuré.
- `POST /api/v1/login/phone/code` (public) — `{"phone": "699112233"}`. Toujours `202` pour un numéro valide, qu’il ouvre un compte ou non.
- `POST /api/v1/login/phone` (public) — `{"phone": "699112233", "code": "123456"}` ; même réponse que `/login`. `401` si le code est faux, expiré ou déjà utilisé, `429` après trop d’essais.
- `GET|PUT|DELETE /api/v1/guardians/me/phone-access`, `POST /api/v1/guardians/me/phone-access/code` — le parent connecté ajoute, remplace ou retire son numéro ; l’ajout exige le code reçu.
- `POST .../students/{studentId}/guardians/{guardianId}/phone-access` (`can_guardian_link`) — l’école ouvre l’accès avec le numéro de la fiche, ou remplace le numéro d’un compte sans e-mail. `409` : `GUARDIAN_PHONE_MISSING`, `GUARDIAN_SHARED` (parent lié à une autre école), `GUARDIAN_ACCESS_ACTIVE` (compte avec e-mail), `PHONE_IN_USE`.

Règles : code valable 10 minutes, 5 essais, 1 envoi par minute et 5 par heure pour un numéro, `SMS_MAX_CODES_PER_HOUR` envois par heure au total. Seuls les comptes dont tous les rôles sont `PARENT` peuvent se connecter ainsi.

### SMS envoyés aux parents

Événements : nouvelle absence non justifiée (aujourd’hui ou hier), rappel de paiement, bulletin publié, accès par téléphone ouvert par l’école. Chaque message est écrit dans la transaction de l’événement puis envoyé en arrière-plan : 5 essais, abandon après 24 heures, un seul message par événement.

- `GET|PUT /api/v1/establishments/{establishmentId}/notification-settings` — `smsAbsence`, `smsPaymentReminder`, `smsReportCard` (faux par défaut) et `monthlySmsLimit`. La réponse ajoute `smsAvailable`, `smsUsedThisMonth` et `smsFailedThisMonth`.

Variables : `ORANGE_SMS_CLIENT_ID`, `ORANGE_SMS_CLIENT_SECRET`, `ORANGE_SMS_SENDER` et `ORANGE_SMS_SENDER_NAME`. Sans elles, aucun SMS ne part.

## Paiement en ligne des frais (V62)

Le parent règle un frais de son enfant par Orange Money ou MTN MoMo sur la page de paiement de Notch Pay. Chaque école utilise **son propre compte** : l’argent lui arrive directement. Ces paiements sont distincts des abonnements SaaS.

### École

- `GET|PUT|DELETE .../online-payment-settings` (`can_payment_method_update`) — `PUT {"publicKey": "pk.…"}`. La clé est chiffrée et n’est jamais renvoyée ; seul `keyHint` l’est. `400` : `INVALID_KEY`, `TEST_KEY_REFUSED` ; `503` : `ENCRYPTION_NOT_CONFIGURED`.
- `GET .../online-payments?status=TO_REVIEW` (`can_tuition_read`) — les 100 plus récents.
- `POST .../online-payments/{id}/retry` (`can_payment_record`) — enregistre un paiement à vérifier une fois la cause corrigée.
- `POST .../online-payments/{id}/resolution` (`can_payment_record`) — `{"note": "Remboursé le…"}`. Classe le paiement sans créer de reçu.

### Parent

Préfixe : `.../guardians/me/children/{studentId}/school-years/{academicYearId}`.

- `GET /tuition-fees/{chargeId}/online-payment-options` (`can_guardian_payment_write`) — moyens actifs, solde, montant attendu, paiement partiel admis, paiement en attente.
- `POST /tuition-fees/{chargeId}/online-payments` (`can_guardian_payment_write`) — `{"amount": 25000, "methodCode": "…", "phone": "699112233"}`. Ouvrir ensuite `authorizationUrl`. Montants entiers en XAF, 100 au minimum. Un seul paiement en attente par frais (`PAYMENT_IN_PROGRESS`).
- `GET /online-payments`, `GET /online-payments/{id}` (`can_guardian_read_children`) — le second vérifie l’état auprès de Notch Pay.
- `DELETE /online-payments/{id}` (`can_guardian_payment_write`) — annule ; renvoie l’état réel, qui peut être `RECORDED`.

### États

`PENDING` en attente · `RECORDED` reçu créé · `TO_REVIEW` argent reçu mais non imputé, l’école doit agir · `RESOLVED` classé par l’école · `FAILED`, `CANCELED`, `EXPIRED` sans encaissement.

`issue` d’un paiement à vérifier : `BALANCE_EXCEEDED`, `AMOUNT_MISMATCH`, `FEE_UNAVAILABLE`, `PAYMENT_ORDER_BLOCKED`, `PARTIAL_PAYMENT_REFUSED` ou `PAYMENT_DEROGATION_REQUIRED`.

Le retour du navigateur ne valide jamais un paiement : le serveur lit l’état et le montant chez Notch Pay, à la consultation et par une tâche régulière. Notch Pay reçoit seulement le numéro à débiter, le montant et le libellé « Frais scolaires ». Sa page regroupe Orange Money et MTN MoMo : le parent y saisit le numéro à débiter. Le reçu porte le moyen choisi dans l’application (`methodCode`), même si le parent utilise l’autre opérateur sur cette page.

Variables : `ONLINE_PAYMENT_ENCRYPTION_KEY` (32 octets en Base64) et `ONLINE_PAYMENT_TEST_KEYS_ALLOWED` (`false` par défaut).

## Interface de développement

La console H2 est une interface Web, pas une route REST. Elle est activée uniquement avec le profil `local` et accessible à `http://localhost:8080/h2-console`. Connexion locale : URL JDBC `jdbc:h2:mem:gestion_ecole`, utilisateur `sa`, mot de passe vide.

### Clôture de caisse

Base : `/api/v1/establishments/{establishmentId}/cash-closings`. Licence et module des frais scolaires. Chaque compte clôture sa propre caisse ; une clôture n’est jamais modifiée.

Une clôture reprend tous les mouvements du caissier absents des clôtures précédentes ; la première commence au début du jour, dans le fuseau des rappels de l’établissement. Un paiement tardif ou une journée oubliée entre donc dans la suivante. Règles d’attribution : une annulation (`VOID`) suit l’auteur du paiement ; un remboursement suit la personne qui l’a demandé, pas son valideur ; un trop-perçu gardé en avoir compte dans le moyen de paiement utilisé ; un avoir remboursé est réputé rendu en espèces ; régler avec un avoir n’est pas un mouvement.

- `GET /current` — `cashier`, `since`, `operations`, `lines` (`paymentMethodCode`, `paymentMethodName`, `currency`, `received`, `returned`, `expected`).
- `POST` — `{"lines": [{"paymentMethodCode": "CASH", "currency": "XAF", "expected": 500, "openingFloat": 100, "counted": 600}], "comment": null}`. `expected` est le montant affiché, hors fonds de caisse ; toutes les lignes affichées sont obligatoires. `openingFloat` est réservé aux espèces. `201` avec `expected` (fonds compris), `counted` et `difference`. `409` `CASH_MOVED` si un mouvement est arrivé depuis l’affichage, `409` `NOTHING_TO_CLOSE`, `400` `DIFFERENCE_COMMENT_REQUIRED` si un écart n’est pas expliqué.
- `GET ?from=&to=&page=0&size=10` — clôtures, la plus récente d’abord : toutes avec `can_payment_closing_read`, sinon celles de l’appelant. `own` signale les siennes.
- `POST /{closingId}/verification` — `{"comment": null}` : seconde signature par une autre personne. `409` `SELF_VERIFICATION` ou `ALREADY_VERIFIED`.

## Permissions explicites par opération (V18)

Ce tableau décrit le contrôle fonctionnel de chaque méthode. Les sections précédentes détaillent les corps, réponses et erreurs métier. Les chemins contenant `{establishmentId}` exigent le périmètre correspondant ; ceux contenant `{academicYearId}` exigent en plus l’appartenance de l’année. Les endpoints de lecture ne prennent pas de corps ; les créations/modifications conservent leurs DTO documentés. Les méthodes de suppression ou acceptation renvoient `204`, les créations `201`, les autres opérations `200`, selon leurs sections détaillées.

| Méthode | URL | Expression `@PreAuthorize` |
| --- | --- | --- |
| GET | `/api/v1/establishments/{establishmentId}/online-payment-settings` | `hasAuthority('can_payment_method_update')` |
| PUT | `/api/v1/establishments/{establishmentId}/online-payment-settings` | `hasAuthority('can_payment_method_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/online-payment-settings` | `hasAuthority('can_payment_method_update')` |
| GET | `/api/v1/establishments/{establishmentId}/online-payments` | `hasAuthority('can_tuition_read')` |
| POST | `/api/v1/establishments/{establishmentId}/online-payments/{onlinePaymentId}/retry` | `hasAuthority('can_payment_record')` |
| POST | `/api/v1/establishments/{establishmentId}/online-payments/{onlinePaymentId}/resolution` | `hasAuthority('can_payment_record')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/tuition-fees/{chargeId}/online-payment-options` | `hasAuthority('can_guardian_payment_write')` |
| POST | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/tuition-fees/{chargeId}/online-payments` | `hasAuthority('can_guardian_payment_write')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/online-payments` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/online-payments/{onlinePaymentId}` | `hasAuthority('can_guardian_read_children')` |
| DELETE | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/online-payments/{onlinePaymentId}` | `hasAuthority('can_guardian_payment_write')` |
| GET | `/api/v1/guardians/me/phone-access` | `hasAuthority('can_guardian_read_children')` |
| PUT | `/api/v1/guardians/me/phone-access` | `hasAuthority('can_guardian_read_children')` |
| DELETE | `/api/v1/guardians/me/phone-access` | `hasAuthority('can_guardian_read_children')` |
| POST | `/api/v1/guardians/me/phone-access/code` | `hasAuthority('can_guardian_read_children')` |
| POST | `/api/v1/establishments/{establishmentId}/students/{studentId}/guardians/{guardianId}/phone-access` | `hasAuthority('can_guardian_link')` |
| GET | `/api/v1/establishments/{establishmentId}/notification-settings` | `hasAuthority('can_establishment_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/notification-settings` | `hasAuthority('can_establishment_update')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions` | `hasAuthority('can_exam_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions` | `hasAuthority('can_exam_write')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions/{sessionId}` | `hasAuthority('can_exam_write')` |
| DELETE | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions/{sessionId}` | `hasAuthority('can_exam_write')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions/{sessionId}/eligible-students` | `hasAuthority('can_exam_write')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions/{sessionId}/candidates` | `hasAuthority('can_exam_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions/{sessionId}/candidates` | `hasAuthority('can_exam_write')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions/{sessionId}/candidates/{candidateId}` | `hasAuthority('can_exam_write')` |
| DELETE | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions/{sessionId}/candidates/{candidateId}` | `hasAuthority('can_exam_write')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/exam-sessions/{sessionId}/candidates/export` | `hasAuthority('can_exam_read')` |
| GET | `/api/v1/establishments/{establishmentId}/logo` | `hasAuthority('can_establishment_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/logo` | `hasAuthority('can_establishment_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/logo` | `hasAuthority('can_establishment_update')` |
| GET | `/api/v1/establishments/{establishmentId}/students/{studentId}/photo` | `hasAuthority('can_student_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/students/{studentId}/photo` | `hasAuthority('can_student_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/students/{studentId}/photo` | `hasAuthority('can_student_update')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/settings` | `hasAuthority('can_grade_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/settings` | `hasAuthority('can_grade_configure')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/classes/{schoolClassId}/coefficients` | `hasAuthority('can_grade_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/classes/{schoolClassId}/coefficients` | `hasAuthority('can_grade_configure')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/classrooms/{classroomId}/assessments` | `hasAuthority('can_grade_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/classrooms/{classroomId}/assessments` | `hasAuthority('can_grade_write')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/assessments/{assessmentId}` | `hasAuthority('can_grade_write')` |
| DELETE | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/assessments/{assessmentId}` | `hasAuthority('can_grade_write')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/assessments/{assessmentId}/scores` | `hasAuthority('can_grade_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/assessments/{assessmentId}/scores` | `hasAuthority('can_grade_write')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/classrooms/{classroomId}/results/{scopeId}` | `hasAuthority('can_grade_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/classrooms/{classroomId}/results/{scopeId}/council` | `hasAuthority('can_grade_publish')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/classrooms/{classroomId}/results/{scopeId}/publication` | `hasAuthority('can_grade_publish')` |
| DELETE | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/classrooms/{classroomId}/results/{scopeId}/publication` | `hasAuthority('can_grade_publish')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/grades/classrooms/{classroomId}/results/{scopeId}/students/{studentId}/pdf` | `hasAuthority('can_grade_read')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/report-cards` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/exams` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/report-cards/{reportCardId}/pdf` | `hasAuthority('can_guardian_read_children')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollments/{enrollmentId}/repeating` | `hasAuthority('can_enrollment_update')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/attendance` | `hasAuthority('can_attendance_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/attendance/{date}` | `hasAuthority('can_attendance_write')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/attendance` | `hasAuthority('can_attendance_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/attendance/search` | `hasAuthority('can_attendance_read')` |
| POST | `/api/v1/establishments/{establishmentId}/employees` | `hasAuthority('can_employee_create') and (#request.directRoleCodes() == null or !#request.directRoleCodes().contains('ESTABLISHMENT_ADMIN') or hasAuthority('can_employee_assign_administrator'))` |
| PATCH | `/api/v1/establishments/{establishmentId}/employees/{employeeId}` | `hasAuthority('can_employee_update')` |
| PUT | `/api/v1/establishments/{establishmentId}/employees/{employeeId}/roles` | `hasAuthority('can_employee_assign_roles') and (!#request.roleCodes().contains('ESTABLISHMENT_ADMIN') or hasAuthority('can_employee_assign_administrator'))` |
| DELETE | `/api/v1/establishments/{establishmentId}/employees/{employeeId}` | `hasAuthority('can_employee_delete')` |
| POST | `/api/v1/establishments/{establishmentId}/employees/{employeeId}/invitation` | `hasAuthority('can_employee_create')` |
| POST | `/api/v1/establishments/{establishmentId}/employees/{employeeId}/reactivation` | `hasAuthority('can_employee_delete')` |
| POST | `/api/v1/establishments/{establishmentId}/reactivation` | `hasAuthority('can_establishment_delete')` |
| GET | `/api/v1/establishments/{establishmentId}/campuses` | `hasAuthority('can_campus_read')` |
| GET | `/api/v1/establishments/{establishmentId}/campuses/summary` | `hasAuthority('can_campus_read')` |
| POST | `/api/v1/establishments/{establishmentId}/campuses` | `hasAuthority('can_campus_create')` |
| PATCH | `/api/v1/establishments/{establishmentId}/campuses/{campusId}` | `hasAuthority('can_campus_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/campuses/{campusId}` | `hasAuthority('can_campus_delete')` |
| PATCH | `/api/v1/establishments/{establishmentId}/students/{studentId}/status` | `hasAuthority('can_student_status_update')` |
| GET | `/api/v1/establishments/{establishmentId}/students/{studentId}/status-history` | `hasAuthority('can_student_read')` |
| GET | `/api/v1/establishments/{establishmentId}/audit-events` | `hasAuthority('can_audit_event_read')` |
| GET | `/api/v1/admin/audit-events` | `hasAuthority('can_platform_audit_event_read')` |
| POST | `/api/v1/logout` | `PUBLIC` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classroom-assignment-candidates` | `hasAuthority('can_enrollment_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/students` | `hasAuthority('can_enrollment_update')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments/{paymentId}/receipt/pdf` | `hasAuthority('can_payment_receipt_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/students/{studentId}/guardians/{guardianId}` | `hasAuthority('can_guardian_update')` |
| GET | `/api/v1/establishments/{establishmentId}/payment-plans` | `hasAuthority('can_payment_plan_read')` |
| POST | `/api/v1/establishments/{establishmentId}/payment-plans` | `hasAuthority('can_payment_plan_create')` |
| DELETE | `/api/v1/establishments/{establishmentId}/payment-plans/{planId}` | `hasAuthority('can_payment_plan_delete')` |
| GET | `/api/v1/establishments/{establishmentId}/cash-closings/current` | `hasAuthority('can_payment_closing_create')` |
| POST | `/api/v1/establishments/{establishmentId}/cash-closings` | `hasAuthority('can_payment_closing_create')` |
| GET | `/api/v1/establishments/{establishmentId}/cash-closings` | `hasAuthority('can_payment_closing_read') or hasAuthority('can_payment_closing_create')` |
| POST | `/api/v1/establishments/{establishmentId}/cash-closings/{closingId}/verification` | `hasAuthority('can_payment_closing_verify')` |
| GET | `/api/v1/establishments/{establishmentId}/payment-changes` | `hasAuthority('can_payment_change_read')` |
| GET | `/api/v1/establishments/{establishmentId}/payment-changes/pending-count` | `hasAuthority('can_payment_change_review')` |
| POST | `/api/v1/establishments/{establishmentId}/payment-changes/payment-plans` | `hasAuthority('can_payment_change_create')` |
| POST | `/api/v1/establishments/{establishmentId}/payment-changes/school-years/{academicYearId}/fee-collections` | `hasAuthority('can_payment_change_create')` |
| POST | `/api/v1/establishments/{establishmentId}/payment-changes/school-years/{academicYearId}/students/{studentId}/payment-schedules/{chargeId}/adjustments` | `hasAuthority('can_payment_change_create')` |
| POST | `/api/v1/establishments/{establishmentId}/payment-changes/school-years/{academicYearId}/payments/{paymentId}/reversals` | `hasAuthority('can_payment_change_create')` |
| POST | `/api/v1/establishments/{establishmentId}/payment-changes/students/{studentId}/credit-refunds` | `hasAuthority('can_payment_change_create')` |
| POST | `/api/v1/establishments/{establishmentId}/payment-changes/{changeId}/approval` | `hasAuthority('can_payment_change_review')` |
| POST | `/api/v1/establishments/{establishmentId}/payment-changes/{changeId}/rejection` | `hasAuthority('can_payment_change_review')` |
| GET | `/api/v1/establishments/{establishmentId}/payment-changes/settings` | `hasAuthority('can_payment_change_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/payment-changes/settings` | `hasAuthority('can_payment_change_settings_update')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollment-finance/preview` | `hasAuthority('can_payment_schedule_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payment-installments` | `hasAuthority('can_payment_schedule_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/financial-summary` | `hasAuthority('can_payment_schedule_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/payment-batches` | `hasAuthority('can_payment_record') and (#r.allocations()==null or #r.allocations().isEmpty() or hasAuthority('can_payment_allocate'))` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/payment-schedules/{chargeId}/adjustments` | `hasAuthority('can_payment_schedule_update') and ((#r.kind().name()!='DISCOUNT' and #r.kind().name()!='WAIVE' and #r.kind().name()!='CANCEL') or hasAuthority('can_payment_schedule_override'))` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments/{paymentId}/reversals` | `hasAuthority('can_payment_refund')` |
| POST | `/api/v1/establishments/{establishmentId}/students/{studentId}/credit-refunds` | `hasAuthority('can_payment_refund')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollments/{enrollmentId}/cancellation` | `hasAuthority('can_enrollment_cancel') and hasAuthority('can_payment_schedule_override')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/payment-schedules/{chargeId}/events` | `hasAuthority('can_payment_schedule_read')` |
| GET | `/api/v1/establishments/{establishmentId}/payment-reminder-settings` | `hasAuthority('can_payment_schedule_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/payment-reminder-settings` | `hasAuthority('can_payment_reminder_update')` |
| GET | `/api/v1/establishments/{establishmentId}/payment-notifications` | `hasAuthority('can_payment_schedule_read')` |
| GET | `/api/v1/guardian/payment-notifications` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/tuition-fee-types/payment-order` | `hasAuthority('can_tuition_fee_type_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/tuition-fee-types/payment-order` | `hasAuthority('can_tuition_fee_type_update')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/reports/students` | `hasAuthority('can_student_report_read') and hasAuthority('can_student_read') and hasAuthority('can_tuition_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/reports/students/export` | `hasAuthority('can_student_report_read') and hasAuthority('can_student_read') and hasAuthority('can_tuition_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/reports/students/export/pdf` | `hasAuthority('can_student_report_read') and hasAuthority('can_student_read') and hasAuthority('can_tuition_read')` |
| POST | `/api/v1/employees/invitations/accept` | `PUBLIC` |
| GET | `/api/v1/establishments/{establishmentId}/employees` | `hasAuthority('can_employee_read')` |
| GET | `/api/v1/establishments/{establishmentId}/employees/search` | `hasAuthority('can_employee_read')` |
| GET | `/api/v1/establishments/{establishmentId}/employees/me` | `hasAuthority('can_employee_read_self')` |
| GET | `/api/v1/establishments/{establishmentId}/employees/{employeeId}` | `hasAuthority('can_employee_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/students` | `hasAuthority('can_enrollment_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/students/search` | `hasAuthority('can_enrollment_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollments` | `hasAuthority('can_enrollment_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollments` | `hasAuthority('can_enrollment_create') and (#request.newStudent() == null or hasAuthority('can_student_create')) and (!#request.requiresFinancialOverride() or hasAuthority('can_payment_schedule_override'))` |
| PATCH | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollments/{enrollmentId}` | `hasAuthority('can_enrollment_update')` |
| GET | `/api/v1/establishments` | `hasAuthority('can_establishment_read')` |
| POST | `/api/v1/establishments` | `hasAuthority('can_establishment_onboard')` |
| PATCH | `/api/v1/establishments/{establishmentId}` | `hasAuthority('can_establishment_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}` | `hasAuthority('can_establishment_delete')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/summary` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/tuition-fees` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/tuition-fees/{chargeId}/payments` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/attendance` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/attendance/search` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/absence-justifications` | `hasAuthority('can_guardian_read_children')` |
| POST | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/absence-justifications` | `hasAuthority('can_guardian_absence_write')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/absence-justifications/{justificationId}/document` | `hasAuthority('can_guardian_read_children')` |
| DELETE | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/absence-justifications/{justificationId}` | `hasAuthority('can_guardian_absence_write')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/absence-justifications` | `hasAuthority('can_attendance_write')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/absence-justifications/{justificationId}/document` | `hasAuthority('can_attendance_write')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/absence-justifications/{justificationId}/review` | `hasAuthority('can_attendance_write')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/tuition-fees/{chargeId}/payments/search` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/learning-content` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/learning-content/{contentId}` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/learning-content/{contentId}/attachments` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/learning-content/{contentId}/attachments/{attachmentId}` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/students/{studentId}/guardians` | `hasAuthority('can_guardian_read')` |
| POST | `/api/v1/establishments/{establishmentId}/students/{studentId}/guardians` | `hasAuthority('can_guardian_link')` |
| PATCH | `/api/v1/establishments/{establishmentId}/students/{studentId}/guardians/{guardianId}` | `hasAuthority('can_guardian_update')` |
| POST | `/api/v1/establishments/{establishmentId}/students/{studentId}/guardians/{guardianId}/invitation` | `hasAuthority('can_guardian_link')` |
| DELETE | `/api/v1/establishments/{establishmentId}/students/{studentId}/guardians/{guardianId}` | `hasAuthority('can_guardian_unlink')` |
| POST | `/api/v1/guardians/invitations/accept` | `PUBLIC` |
| GET | `/api/v1/guardians/me/children` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/learning-content` | `hasAuthority('can_learning_content_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/learning-content` | `hasAuthority('can_learning_content_create')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/learning-content/{contentId}` | `hasAuthority('can_learning_content_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/learning-content/{contentId}` | `hasAuthority('can_learning_content_update')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/learning-content/{contentId}/publish` | `hasAuthority('can_learning_content_publish')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/learning-content/{contentId}/archive` | `hasAuthority('can_learning_content_archive')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/learning-content/{contentId}/attachments` | `hasAuthority('can_learning_content_update')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/learning-content/{contentId}/attachments` | `hasAuthority('can_learning_content_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/learning-content/{contentId}/attachments/{attachmentId}` | `hasAuthority('can_learning_content_read')` |
| GET | `/api/v1/establishments/{establishmentId}/license` | `hasAuthority('can_license_read')` |
| GET | `/api/v1/admin/license-offers` | `hasAuthority('can_license_offer_read')` |
| POST | `/api/v1/admin/license-offers` | `hasAuthority('can_license_offer_create')` |
| POST | `/api/v1/admin/establishments/{establishmentId}/licenses` | `hasAuthority('can_license_assign')` |
| POST | `/api/v1/admin/establishments/{establishmentId}/licenses/{licenseId}/suspend` | `hasAuthority('can_license_suspend')` |
| POST | `/api/v1/admin/establishments/{establishmentId}/licenses/{licenseId}/reactivate` | `hasAuthority('can_license_reactivate')` |
| POST | `/api/v1/admin/establishments/{establishmentId}/licenses/{licenseId}/end` | `hasAuthority('can_license_end')` |
| GET | `/api/v1/admin/establishments/{establishmentId}/licenses/{licenseId}/events` | `hasAuthority('can_license_event_read')` |
| GET | `/api/v1/establishments/{establishmentId}/positions` | `hasAuthority('can_position_read')` |
| POST | `/api/v1/establishments/{establishmentId}/positions` | `hasAuthority('can_position_create')` |
| PATCH | `/api/v1/establishments/{establishmentId}/positions/{positionId}` | `hasAuthority('can_position_update')` |
| PUT | `/api/v1/establishments/{establishmentId}/positions/{positionId}/roles` | `hasAuthority('can_position_assign_roles')` |
| DELETE | `/api/v1/establishments/{establishmentId}/positions/{positionId}` | `hasAuthority('can_position_delete')` |
| GET | `/api/v1/dashboard` | `hasAuthority('can_dashboard_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/dashboard` | `hasAuthority('can_dashboard_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classrooms/rollover` | `hasAuthority('can_school_year_rollover')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classrooms/rollover` | `hasAuthority('can_school_year_rollover')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms` | `hasAuthority('can_school_class_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}` | `hasAuthority('can_school_class_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms` | `hasAuthority('can_school_class_create')` |
| PATCH | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}` | `hasAuthority('can_school_class_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}` | `hasAuthority('can_school_class_delete')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years` | `hasAuthority('can_academic_year_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years` | `hasAuthority('can_academic_year_create')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}` | `hasAuthority('can_academic_year_read')` |
| PATCH | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}` | `hasAuthority('can_academic_year_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}` | `hasAuthority('can_academic_year_delete')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/periods` | `hasAuthority('can_academic_period_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/periods` | `hasAuthority('can_academic_period_create')` |
| PATCH | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/periods/{periodId}` | `hasAuthority('can_academic_period_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/periods/{periodId}` | `hasAuthority('can_academic_period_delete')` |
| GET | `/api/v1/establishments/{establishmentId}/classes` | `hasAuthority('can_school_class_read')` |
| GET | `/api/v1/establishments/{establishmentId}/classes/search` | `hasAuthority('can_school_class_read')` |
| GET | `/api/v1/establishments/{establishmentId}/classes/series` | `hasAuthority('can_school_class_read')` |
| GET | `/api/v1/establishments/{establishmentId}/classes/{schoolClassId}` | `hasAuthority('can_school_class_read')` |
| POST | `/api/v1/establishments/{establishmentId}/classes` | `hasAuthority('can_school_class_create')` |
| POST | `/api/v1/establishments/{establishmentId}/classes/bulk` | `hasAuthority('can_school_class_create')` |
| PATCH | `/api/v1/establishments/{establishmentId}/classes/{schoolClassId}` | `hasAuthority('can_school_class_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/classes/{schoolClassId}` | `hasAuthority('can_school_class_delete')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/subjects` | `hasAuthority('can_class_subject_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/subjects/{subjectId}` | `hasAuthority('can_class_subject_assign')` |
| DELETE | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/subjects/{subjectId}` | `hasAuthority('can_class_subject_unassign')` |
| GET | `/api/v1/establishments/{establishmentId}/subjects` | `hasAuthority('can_subject_read')` |
| GET | `/api/v1/establishments/{establishmentId}/subjects/{subjectId}` | `hasAuthority('can_subject_read')` |
| POST | `/api/v1/establishments/{establishmentId}/subjects` | `hasAuthority('can_subject_create')` |
| POST | `/api/v1/establishments/{establishmentId}/subjects/batch` | `hasAuthority('can_subject_create')` |
| PATCH | `/api/v1/establishments/{establishmentId}/subjects/{subjectId}` | `hasAuthority('can_subject_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/subjects/{subjectId}` | `hasAuthority('can_subject_delete')` |
| POST | `/api/v1/login` | `PUBLIC` |
| POST | `/api/v1/refresh` | `PUBLIC` |
| GET | `/api/v1/establishments/{establishmentId}/roles` | `hasAuthority('can_role_read')` |
| POST | `/api/v1/establishments/{establishmentId}/roles` | `hasAuthority('can_role_create')` |
| PUT | `/api/v1/establishments/{establishmentId}/roles/{code}` | `hasAuthority('can_role_update')` |
| GET | `/api/v1/establishments/{establishmentId}/permissions` | `hasAuthority('can_permission_read')` |
| PUT | `/api/v1/user/me/password` | `hasAuthority('can_user_change_password')` |
| POST | `/api/v1/role` | `hasAuthority('can_platform_role_create')` |
| PUT | `/api/v1/role/{code}` | `hasAuthority('can_platform_role_update')` |
| GET | `/api/v1/user` | `hasAuthority('can_user_read')` |
| GET | `/api/v1/role` | `hasAuthority('can_platform_role_read')` |
| GET | `/api/v1/permission` | `hasAuthority('can_permission_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/fee-collections/form` | `hasAuthority('can_payment_record') and hasAuthority('can_tuition_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/fee-collections/charges` | `hasAuthority('can_enrollment_create')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/fee-collections` | `hasAuthority('can_payment_record')`, plus `can_tuition_create` avec `otherFee` et `can_payment_schedule_override` avec `derogationReason` |
| GET | `/api/v1/establishments/{establishmentId}/students` | `hasAuthority('can_student_read')` |
| POST | `/api/v1/establishments/{establishmentId}/students` | `hasAuthority('can_student_create')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/enrollment-certificate` | `hasAuthority('can_enrollment_certificate_read') or hasAuthority('can_enrollment_certificate_send')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/enrollment-certificate/pdf` | `hasAuthority('can_enrollment_certificate_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/enrollment-certificate/email` | `hasAuthority('can_enrollment_certificate_send')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/student-imports` | `hasAuthority('can_student_import') and hasAuthority('can_student_create') and hasAuthority('can_enrollment_create') and hasAuthority('can_guardian_link') and (#deferralApprovalReason == null or hasAuthority('can_payment_schedule_override'))` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/student-imports/{importId}` | `hasAuthority('can_student_import')` |
| GET | `/api/v1/establishments/{establishmentId}/students/{studentId}` | `hasAuthority('can_student_read')` |
| PATCH | `/api/v1/establishments/{establishmentId}/students/{studentId}` | `hasAuthority('can_student_update') and (#request.healthNotes() == null or hasAuthority('can_student_health_read'))` |
| DELETE | `/api/v1/establishments/{establishmentId}/students/{studentId}` | `hasAuthority('can_student_delete')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/timetable` | `hasAuthority('can_timetable_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/timetable/{entryId}` | `hasAuthority('can_timetable_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/timetable` | `hasAuthority('can_timetable_create')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/timetable/{entryId}` | `hasAuthority('can_timetable_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/timetable/{entryId}` | `hasAuthority('can_timetable_delete')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/timetable/copy` | `hasAuthority('can_timetable_copy') and (#request.replaceExisting() == null or !#request.replaceExisting() or hasAuthority('can_timetable_delete'))` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/timetable/day` | `hasAuthority('can_timetable_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/classes/{schoolClassId}/classrooms/{classroomId}/timetable/week` | `hasAuthority('can_timetable_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/timetable/non-working-days` | `hasAuthority('can_timetable_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/timetable/non-working-days` | `hasAuthority('can_timetable_update')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees` | `hasAuthority('can_tuition_read')` |
| GET | `/api/v1/establishments/{establishmentId}/tuition-fee-types` | `hasAuthority('can_tuition_fee_type_read')` |
| POST | `/api/v1/establishments/{establishmentId}/tuition-fee-types` | `hasAuthority('can_tuition_fee_type_create')` |
| PATCH | `/api/v1/establishments/{establishmentId}/tuition-fee-types/{feeTypeId}` | `hasAuthority('can_tuition_fee_type_update')` |
| PUT | `/api/v1/establishments/{establishmentId}/tuition-fee-types/{feeTypeId}/certificate-requirement` | `hasAuthority('can_tuition_fee_type_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/tuition-fee-types/{feeTypeId}` | `hasAuthority('can_tuition_fee_type_delete')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees` | `hasAuthority('can_tuition_create') and (#request.paymentTerms() == null or hasAuthority('can_payment_plan_create')) and (#request.deferralApprovalReason() == null or hasAuthority('can_payment_schedule_override'))` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees/{feeId}` | `hasAuthority('can_tuition_create') and (#request.paymentTerms() == null or hasAuthority('can_payment_plan_create')) and (#request.removePaymentTerms() != true or hasAuthority('can_payment_plan_delete')) and (#request.deferralApprovalReason() == null or hasAuthority('can_payment_schedule_override'))` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees/{feeId}/apply` | `hasAuthority('can_tuition_apply') and (#request == null or #request.deferralApprovalReason() == null or hasAuthority('can_payment_schedule_override'))` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/tuition-fees/outstanding` | `hasAuthority('can_tuition_outstanding_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments` | `hasAuthority('can_tuition_read')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/tuition-fees` | `hasAuthority('can_tuition_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/tuition-fees/{chargeId}/payments` | `hasAuthority('can_payment_record')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments/{paymentId}/receipt` | `hasAuthority('can_payment_receipt_read')` |
| GET | `/api/v1/establishments/{establishmentId}/payment-methods` | `hasAuthority('can_tuition_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/payment-methods` | `hasAuthority('can_payment_method_update')` |
| PATCH | `/api/v1/establishments/{establishmentId}/payment-methods/{code}` | `hasAuthority('can_payment_method_update')` |
| DELETE | `/api/v1/establishments/{establishmentId}/payment-methods/{code}` | `hasAuthority('can_payment_method_delete')` |
| GET | `/api/v1/establishments/{establishmentId}/announcements` | `hasAuthority('can_announcement_read')` |
| POST | `/api/v1/establishments/{establishmentId}/announcements` | `hasAuthority('can_announcement_create')` |
| PATCH | `/api/v1/establishments/{establishmentId}/announcements/{announcementId}` | `hasAuthority('can_announcement_update')` |
| POST | `/api/v1/establishments/{establishmentId}/announcements/{announcementId}/publish` | `hasAuthority('can_announcement_publish')` |
| POST | `/api/v1/establishments/{establishmentId}/announcements/{announcementId}/archive` | `hasAuthority('can_announcement_archive')` |
| GET | `/api/v1/me/announcements` | `hasAuthority('can_communication_read_self')` |
| POST | `/api/v1/me/announcements/{announcementId}/read` | `hasAuthority('can_communication_read_self')` |
| GET | `/api/v1/me/communication-summary` | `hasAuthority('can_communication_read_self')` |
| GET | `/api/v1/establishments/{establishmentId}/conversations` | `hasAuthority('can_conversation_read')` |
| POST | `/api/v1/establishments/{establishmentId}/conversations` | `hasAuthority('can_conversation_create')` |
| GET | `/api/v1/establishments/{establishmentId}/conversations/recipients` | `hasAuthority('can_conversation_create')` |
| GET | `/api/v1/establishments/{establishmentId}/conversations/{conversationId}/messages` | `hasAuthority('can_conversation_read')` |
| POST | `/api/v1/establishments/{establishmentId}/conversations/{conversationId}/messages` | `hasAuthority('can_conversation_reply')` |
| POST | `/api/v1/establishments/{establishmentId}/conversations/{conversationId}/read` | `hasAuthority('can_conversation_read')` |
| POST | `/api/v1/establishments/{establishmentId}/conversations/{conversationId}/close` | `hasAuthority('can_conversation_close')` |
| GET | `/api/v1/guardians/me/conversations` | `hasAuthority('can_guardian_read_children')` |
| POST | `/api/v1/guardians/me/conversations` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/guardians/me/conversations/{conversationId}/messages` | `hasAuthority('can_guardian_read_children')` |
| POST | `/api/v1/guardians/me/conversations/{conversationId}/messages` | `hasAuthority('can_guardian_read_children')` |
| POST | `/api/v1/guardians/me/conversations/{conversationId}/read` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions` | `hasAuthority('can_remote_session_read')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions` | `hasAuthority('can_remote_session_create')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions/{sessionId}` | `hasAuthority('can_remote_session_read')` |
| PATCH | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions/{sessionId}` | `hasAuthority('can_remote_session_update')` |
| POST | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions/{sessionId}/cancel` | `hasAuthority('can_remote_session_cancel')` |
| GET | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions/{sessionId}/participation` | `hasAuthority('can_remote_session_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/remote-sessions/{sessionId}/participation` | `hasAuthority('can_remote_session_attendance_write')` |
| GET | `/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/remote-sessions` | `hasAuthority('can_guardian_read_children')` |
| GET | `/api/v1/establishments/{establishmentId}/subscription` | `hasAuthority('can_subscription_read')` |
| POST | `/api/v1/password-resets` | Public |
| POST | `/api/v1/password-resets/confirm` | Public |
| POST | `/api/v1/parent-registrations` | Public |
| POST | `/api/v1/parent-registrations/confirm` | Public |
| GET | `/api/v1/parent/admission-schools` | `hasAuthority('can_guardian_admission_read')` |
| GET | `/api/v1/parent/admission-schools/{schoolId}` | `hasAuthority('can_guardian_admission_read')` |
| GET | `/api/v1/parent/admission-requests` | `hasAuthority('can_guardian_admission_read')` |
| POST | `/api/v1/parent/admission-requests` | `hasAuthority('can_guardian_admission_write')` |
| GET | `/api/v1/parent/admission-requests/{requestId}` | `hasAuthority('can_guardian_admission_read')` |
| PUT | `/api/v1/parent/admission-requests/{requestId}` | `hasAuthority('can_guardian_admission_write')` |
| POST | `/api/v1/parent/admission-requests/{requestId}/documents` | `hasAuthority('can_guardian_admission_write')` |
| GET | `/api/v1/parent/admission-requests/{requestId}/documents/{documentId}` | `hasAuthority('can_guardian_admission_read')` |
| DELETE | `/api/v1/parent/admission-requests/{requestId}/documents/{documentId}` | `hasAuthority('can_guardian_admission_write')` |
| POST | `/api/v1/parent/admission-requests/{requestId}/submit` | `hasAuthority('can_guardian_admission_write')` |
| POST | `/api/v1/parent/admission-requests/{requestId}/withdraw` | `hasAuthority('can_guardian_admission_write')` |
| POST | `/api/v1/parent/admission-requests/{requestId}/invitation/accept` | `hasAuthority('can_guardian_admission_write')` |
| GET | `/api/v1/establishments/{establishmentId}/admission-settings` | `hasAuthority('can_admission_read')` |
| PUT | `/api/v1/establishments/{establishmentId}/admission-settings` | `hasAuthority('can_admission_settings_update')` |
| GET | `/api/v1/establishments/{establishmentId}/admissions` | `hasAuthority('can_admission_read')` |
| GET | `/api/v1/establishments/{establishmentId}/admissions/{requestId}` | `hasAuthority('can_admission_read')` |
| GET | `/api/v1/establishments/{establishmentId}/admissions/{requestId}/documents/{documentId}` | `hasAuthority('can_admission_read')` |
| POST | `/api/v1/establishments/{establishmentId}/admissions/{requestId}/request-changes` | `hasAuthority('can_admission_review')` |
| POST | `/api/v1/establishments/{establishmentId}/admissions/{requestId}/reject` | `hasAuthority('can_admission_review')` |
| POST | `/api/v1/establishments/{establishmentId}/admissions/{requestId}/accept` | `hasAuthority('can_admission_review') and hasAuthority('can_student_create')` |
| POST | `/api/v1/establishments/{establishmentId}/admissions/{requestId}/invitation` | `hasAuthority('can_admission_review')` |
| GET | `/api/v1/establishments/{establishmentId}/students/{studentId}/pending-admission` | `hasAuthority('can_guardian_read')` |
| GET | `/api/v1/admin/establishment-modules` | `hasAuthority('can_establishment_module_read')` |
| PUT | `/api/v1/admin/establishment-modules` | `hasAuthority('can_establishment_module_update')` |
| GET | `/api/v1/admin/technical-admins` | `hasAuthority('can_technical_admin_read')` |
| POST | `/api/v1/admin/technical-admins` | `hasAuthority('can_technical_admin_create')` |
| POST | `/api/v1/admin/technical-admins/{technicalAdminId}/invitation` | `hasAuthority('can_technical_admin_create')` |
| POST | `/api/v1/admin/technical-admins/{technicalAdminId}/deactivation` | `hasAuthority('can_technical_admin_update')` |
| POST | `/api/v1/admin/technical-admins/{technicalAdminId}/reactivation` | `hasAuthority('can_technical_admin_update')` |
| POST | `/api/v1/admin/technical-admins/invitations/accept` | Public |
| GET | `/api/v1/admin/subscriptions` | `hasAuthority('can_subscription_read_all')` |
| POST | `/api/v1/admin/establishments/{establishmentId}/subscriptions` | `hasAuthority('can_subscription_create')` |
| POST | `/api/v1/admin/subscriptions/{subscriptionId}/suspend` | `hasAuthority('can_subscription_update')` |
| PUT | `/api/v1/admin/subscriptions/{subscriptionId}/quotas` | `hasAuthority('can_subscription_update')` |
| POST | `/api/v1/admin/subscriptions/{subscriptionId}/reactivate` | `hasAuthority('can_subscription_update')` |
| POST | `/api/v1/admin/subscriptions/{subscriptionId}/cancel` | `hasAuthority('can_subscription_update')` |
| GET | `/api/v1/admin/subscriptions/{subscriptionId}/invoices` | `hasAuthority('can_subscription_read_all')` |
| POST | `/api/v1/admin/subscriptions/{subscriptionId}/invoices` | `hasAuthority('can_saas_invoice_create')` |
| GET | `/api/v1/admin/subscriptions/{subscriptionId}/events` | `hasAuthority('can_subscription_read_all')` |
| POST | `/api/v1/admin/invoices/{invoiceId}/payments` | `hasAuthority('can_saas_payment_record')` |
| POST | `/api/v1/admin/invoices/{invoiceId}/cancel` | `hasAuthority('can_saas_invoice_create')` |
| POST | `/api/v1/admin/payments/{paymentId}/reversal` | `hasAuthority('can_saas_payment_record')` |

### Exemples de migration des contextes

```http
GET /api/v1/establishments/{establishmentId}/employees
GET /api/v1/establishments/{establishmentId}/employees/me
GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/tuition-fees
POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/tuition-fees/{chargeId}/payments
GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments/{paymentId}/receipt
GET /api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}/summary
GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/dashboard?date=2026-10-19
```

Les paiements conservent le corps `{ "amount": 25.00, "paymentMethodCode": "CASH", "reference": "cash-001" }` et la réponse avec reçu. Une créance ou un reçu d’une autre année est refusé sans écrire de paiement. Un parent doit avoir un lien actif avec l’enfant dans l’établissement explicitement indiqué. L’invitation et la modification des rôles du personnel exigent en plus `can_employee_assign_administrator` lorsque `ESTABLISHMENT_ADMIN` est demandé. Les affectations classe/matière conservent leur corps facultatif `classroomTeachers` (salle et employé actifs du contexte), leur caractère atomique et la validation des doublons.

## Modalités de paiement et échéanciers individuels

La conception et les relations sont détaillées dans [docs/payment-schedules-design.md](docs/payment-schedules-design.md). Les six types système restent protégés ; leurs modalités financières sont configurables indépendamment de leurs libellés.

### Règles communes

Toutes les routes établissement ci-dessous exigent un JWT valide, la fonctionnalité `TUITION`, un établissement accessible et la permission indiquée. Les routes annuelles exigent une année active de cet établissement ; les identifiants d’élève, frais, modèle, échéance et paiement sont contrôlés dans ce même périmètre. Aucun privilège implicite n’est déduit d’un rôle administrateur. Les permissions nouvelles sont attribuées explicitement à `ESTABLISHMENT_ADMIN` par V23 et restent révocables/délégables selon les règles existantes.

Les identifiants sont des UUID. Montants : `BigDecimal`, positifs ou nuls selon l’opération, au plus dix chiffres entiers et deux décimales ; un paiement/remboursement est strictement positif. Les pourcentages admettent quatre décimales au maximum, entre 0 et 100. Les devises d’un versement groupé sont homogènes. Les montants ne sont jamais additionnés entre devises.

Erreurs communes : corps/date/UUID invalide `400`, JWT absent/invalide `401`, permission/licence manquante `403`, ressource absente/inactive/étrangère au périmètre `404`, solde ou état incompatible/doublon `409`, au format ProblemDetail. Le refus ne conserve aucune écriture de la transaction.

`Idempotency-Key` est obligatoire pour les versements groupés, ajustements, corrections, remboursements de crédit et annulations d’inscription. Chaîne non vide, 100 caractères maximum, unique dans l’établissement. Une même clé et le même contenu/périmètre rejouent la réponse d’origine ; réutiliser la clé avec un autre contenu ou un autre élève renvoie `409`. Conserver cette clé après une erreur réseau et pour les tentatives de la même opération. Les verrous de l’élève et de la créance sérialisent les encaissements/corrections concurrents. Le CORS autorise cet en-tête.

### `GET /api/v1/establishments/{establishmentId}/payment-plans`

Permission `can_payment_plan_read`. Aucun corps ni filtre. Réponse `200` : tableau de toutes les versions du catalogue de l’établissement, triées de la plus récente à la plus ancienne. Une version contient `id`, `establishmentId`, `feeTypeId`, `feeId`, `academicYearId`, `schoolClassIds`, `studentIds`, `schoolClassId` (compatibilité : la classe si elle est seule, sinon `null`), `enrollmentType`, `name`, `version`, `replacesPlanId`, `defaultPlan`, `enabled`, `terms`, `createdAt`, `createdBy`. Les versions désactivées restent consultables pour expliquer les échéanciers historiques.

### `POST /api/v1/establishments/{establishmentId}/payment-plans`

Permission `can_payment_plan_create`. Réponse `201` avec la version créée. `feeTypeId` est obligatoire et désigne un type actif. `name` est non vide, 120 caractères maximum. Les spécialisations facultatives `feeId`, `academicYearId`, `schoolClassIds` (200 maximum), `studentIds` (500 maximum) et `enrollmentType` (`NEW` ou `RENEWAL`) sont cumulatives. Classes et élèves forment une union : le modèle vaut pour un élève de l’une des classes ou nommé ; deux listes vides visent tous les élèves. L’ancien `schoolClassId` reste accepté sans `schoolClassIds`. Une classe ou un élève d’un autre établissement donne `404`. `academicYearId` est obligatoire avec `feeId`, et le type doit correspondre à ce frais. `defaultPlan` vaut `false` par défaut. Un seul défaut actif est autorisé pour une même combinaison de portées (`409` en cas de doublon).

Une modification crée une version avec `replacesPlanId` : la version précédente doit être active, du même établissement, avec les mêmes type, frais, année et type d’inscription ; les classes et les élèves ciblés peuvent changer. Elle est désactivée pour les nouveaux choix dans la même transaction, sans modifier les échéanciers existants. Une nouvelle branche concurrente de version est refusée.

Lorsque `feeId` désigne un frais de classes et que `schoolClassIds` contient des classes que ce frais ne couvre pas, l’enregistrement les ajoute au frais dans la même transaction et facture leurs élèves déjà inscrits, selon ce modèle. Cette extension exige aussi `can_tuition_create` (`403` sinon, rien n’est enregistré). Retirer une classe du modèle ne la retire pas du frais et n’annule aucune créance. La validation d’une demande de modification de modèle produit le même effet.

Exemple d’acompte et de trois tranches, pour une grille à 300 000 :

```json
{
  "feeTypeId":"44444444-4444-4444-8444-444444444444",
  "feeId":"55555555-5555-4555-8555-555555555555",
  "academicYearId":"22222222-2222-4222-8222-222222222222",
  "name":"Acompte et trois tranches",
  "defaultPlan":true,
  "terms":{
    "mode":"INSTALLMENTS",
    "chargeMode":"ANNUAL",
    "deposit":{"amount":75000},
    "depositRequired":true,
    "installments":[
      {"label":"Première tranche","value":{"amount":75000},"due":{"anchor":"FIXED","date":"2026-10-15"}},
      {"label":"Deuxième tranche","value":{"amount":75000},"due":{"anchor":"FIXED","date":"2027-01-15"}},
      {"label":"Troisième tranche","value":{"amount":75000},"due":{"anchor":"FIXED","date":"2027-04-15"}}
    ],
    "graceDays":5
  }
}
```

`terms.mode` : `FULL`, `INSTALLMENTS`, `DEFERRED`, `PERIODIC`. `chargeMode` : `ANNUAL` répartit le montant total de la grille ; `RECURRING` multiplie son prix unitaire par le nombre d’occurrences restantes à partir de l’inscription, et exige `PERIODIC`. Un frais annuel conserve les échéances fixes déjà passées, sans prorata implicite ; une récurrence ne facture pas les occurrences précédant l’inscription.

Un `Value` contient exactement un `amount` fixe ou un `percentage` ; `basis` vaut `TOTAL` par défaut, ou `BALANCE_AFTER_DEPOSIT`. Le dépôt (`deposit`) est une part du net, jamais un frais additionnel. `depositRequired` vaut `false` par défaut. `depositDate` utilise une règle de date ; absent, il prend la date d’inscription.

`minimumAtEnrollment` définit un montant/pourcentage à régler immédiatement. `maximumDeferred` plafonne le solde différé et peut relever ce minimum. `deferralApprovalRequired` impose une approbation habilitée et un motif si un solde est différé. Pour `FULL`, `fullPaymentBeforeConfirmation` vaut `true` par défaut ; le mettre à `false` autorise un solde ultérieur. Les échéances marquées `requiredAtEnrollment` et l’acompte obligatoire contribuent au minimum. Un minimum individuel dérogatoire exige une permission spécifique.

Chaque tranche `installments` contient `label` (1–120 caractères), `value`, `due`, `requiredAtEnrollment` (défaut `false`), `graceDays` (défaut `0`, 0–365). Pour `FULL`/`DEFERRED`, au plus un item permet de préciser la date du solde ; sa valeur est calculée. Sans item, la date de la grille s’applique. Pour `INSTALLMENTS`, 1–500 items sont requis. Leur somme doit couvrir exactement le solde ; les arrondis calculés sont compensés dans la dernière tranche. Une remise individuelle réduit les dernières tranches fixes, ou recalcule les pourcentages ; un acompte fixe est plafonné au net. Une exonération complète ne crée ni acompte ni créance supplémentaire.

Règles de date `due`/`depositDate` : `{"anchor":"FIXED","date":"2027-01-15"}` ou `{"anchor":"ENROLLMENT","offsetDays":30}`. Ancres relatives : `ENROLLMENT`, `SCHOOL_START`, `CONFIRMATION`, `FIRST_INSTALLMENT`, `PREVIOUS_INSTALLMENT`, `DEPOSIT_PAYMENT` ; décalage entre -3660 et 3660 jours. La première tranche ne peut pas se référencer elle-même. La date relative au dépôt reste `null` tant que celui-ci n’est pas intégralement réglé, puis est fixée lors de son règlement. La date de fin de grâce reste également `null` en attente de l’ancre.

`partialPaymentPolicy` fixe le sort d’un versement inférieur au montant attendu : `ALLOWED` (défaut, comportement historique), `DEROGATION_REQUIRED` ou `REFUSED`. `discountOffer` propose une remise : `label` (120 caractères), `value` (montant ou pourcentage du total, strictement positif), `validUntil` facultatif, `derogationRequired` (défaut `false`). La remise n’est jamais appliquée sans choix explicite et ne l’est qu’une fois ; elle réduit les dernières tranches.

Pour `PERIODIC`, préciser `periodicity` (`WEEKLY`, `MONTHLY`, `QUARTERLY`, `SEMIANNUAL`, `CUSTOM`), `startsOn`, `endsOn`, éventuellement `installmentCount` (1–500), `paymentDay` (1–31). Les jours inexistants sont ramenés au dernier jour valide du mois sans décaler les mois suivants. En `CUSTOM`, les dates fixes ordonnées et uniques viennent des items ; leurs valeurs sont soit toutes fournies, soit toutes omises pour une répartition égale. La plage doit contenir le nombre d’échéances demandé.

### `DELETE /api/v1/establishments/{establishmentId}/payment-plans/{planId}`

Permission `can_payment_plan_delete`. Aucun corps. Réponse `204`, sans corps. Désactive uniquement les nouveaux choix ; les copies déjà appliquées, paiements et références historiques restent conservés. Version absente ou déjà désactivée : `404`.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollment-finance/preview`

Permission `can_payment_schedule_read`. Prévisualisation sans écriture. Corps : `studentId` (absent pour un élève pas encore enregistré, alors `null` dans la réponse), `schoolClassId`, `financialSelections` facultatif (100 maximum). Chaque sélection contient `feeId`, éventuellement `paymentPlanId`, `discountAmount`, `approveDeferral`, `overrideMinimum`, `reason`, `applyProposedDiscount`. Ce dernier applique la remise du modèle ; si elle exige une dérogation, la réponse est `409 DISCOUNT_DEROGATION_REQUIRED` et il faut utiliser `discountAmount` avec `reason`. Les remises et demandes de dérogation doivent être justifiées. L’aperçu ne confère aucune autorisation de les enregistrer.

```json
{"studentId":"66666666-6666-4666-8666-666666666666","schoolClassId":"77777777-7777-4777-8777-777777777777","financialSelections":[]}
```

Réponse `200` : `studentId`, `academicYearId`, `fees`. Chaque élément contient `fee` (grille), `allowedPlans` (versions actives compatibles), `selectedPlanId`, `calculation` (`gross`, `discount`, `net`, `requiredAtEnrollment`, `installments`), `approvalRequired`, `selectionRequired`, `locked`. Une créance déjà configurée expose `locked=true` : son échéancier et ses paiements antérieurs sont conservés ; l’inscription ne peut pas remplacer cette configuration. Sans choix et avec plusieurs modalités dont aucun défaut ne l’emporte (aucun, ou plusieurs aussi précis, par exemple deux listes de classes qui se recoupent), `selectionRequired=true` et `calculation=null` ; sélectionner un modèle puis refaire l’aperçu. Chaque échéance calculée expose ordre, libellé, montant, date, grâce, condition de confirmation et marqueur d’acompte. Le défaut le plus spécifique est préféré : élève nommé, grille, année, classe, type d’inscription. `NEW`/`RENEWAL` est déterminé depuis les inscriptions existantes, sans reprendre les impayés d’une année précédente.

### Extension du `POST .../enrollments` existant

Le corps accepte désormais `financialSelections`, de la même forme que l’aperçu. `can_enrollment_create` reste obligatoire ; aucun versement n’est accepté. Une remise, l’approbation d’un report ou `overrideMinimum:true` exige `can_payment_schedule_override` et un motif. La permission est vérifiée côté serveur même si les champs sont modifiés hors interface.

L’inscription, les créances, leurs modalités figées et les échéances sont enregistrées dans une seule transaction, sans encaissement. Les paiements préexistants sont reconnus sans doublon. La réponse `201` expose `status: ACTIVE`. Une liste de choix avec doublons ou une modalité incohérente renvoie `400` ; une sélection étrangère au contexte renvoie `404`.

### Double validation des opérations de la caisse (V53)

Une demande porte une opération sensible complète. Elle reste `PENDING` jusqu’à l’accord (`APPLIED`) ou au refus (`REJECTED`) d’une autre personne. Si l’établissement a désactivé la double validation, la demande est exécutée aussitôt et la réponse est déjà `APPLIED`, avec `reviewedBy` à `null`. Les routes directes et leurs permissions sont inchangées.

`PaymentChangeResponse` : `id`, `kind` (`PAYMENT_PLAN`, `COLLECTION`, `ADJUSTMENT`, `REVERSAL`, `CREDIT_REFUND`), `status`, `title`, `details` (`label`, `before` nullable, `after`), `reason`, `requestedBy`, `requestedAt`, `reviewedBy`, `reviewedAt`, `reviewComment`, `resultId` (modèle, créance, paiement, correction ou crédit créé ; `null` avant exécution), `ownRequest` (l’appelant est l’auteur).

| Statut | `code` | Cause |
|---|---|---|
| `409` | `PAYMENT_CHANGE_PENDING` | Une demande attend déjà pour le même modèle, la même créance, le même paiement ou le même frais |
| `409` | `PAYMENT_CHANGE_SELF_APPROVAL` | L’auteur ne peut pas valider sa propre demande |

#### Créer une demande

Permission `can_payment_change_create`, en-tête `Idempotency-Key` obligatoire, réponse `201` avec `PaymentChangeResponse`. Une demande visiblement inapplicable est refusée tout de suite, avec les erreurs de l’opération directe.

- `POST /api/v1/establishments/{establishmentId}/payment-changes/payment-plans` : `plan` (corps de création d’un modèle, `replacesPlanId` obligatoire) et `reason`. `400` si rien ne change.
- `POST /api/v1/establishments/{establishmentId}/payment-changes/school-years/{academicYearId}/fee-collections` : corps de l’encaissement ; `feeId` et `derogationReason` obligatoires, `otherFee` refusé. Aucun reçu n’est créé avant l’accord ; le paiement porte ensuite le compte du demandeur.
- `POST /api/v1/establishments/{establishmentId}/payment-changes/school-years/{academicYearId}/students/{studentId}/payment-schedules/{chargeId}/adjustments` : corps de l’ajustement d’échéancier.
- `POST /api/v1/establishments/{establishmentId}/payment-changes/school-years/{academicYearId}/payments/{paymentId}/reversals` : corps de la correction de paiement.
- `POST /api/v1/establishments/{establishmentId}/payment-changes/students/{studentId}/credit-refunds` : corps du remboursement de crédit.

```json
{"kind":"DISCOUNT","discountAmount":10000,"reason":"Fratrie"}
```

#### Consulter et traiter

`GET /api/v1/establishments/{establishmentId}/payment-changes` : permission `can_payment_change_read`. Filtre `status` facultatif, `page` (défaut `0`), `size` (défaut `20`, 1–100). Réponse paginée, demandes en attente d’abord. Avec `can_payment_change_review`, toutes les demandes de l’école ; sinon, seulement celles de l’appelant.

`GET /api/v1/establishments/{establishmentId}/payment-changes/pending-count` : permission `can_payment_change_review`. Réponse `200` : `{"count":3}`, nombre de demandes en attente que l’appelant peut traiter (ses propres demandes sont exclues). Le web l’interroge pour alerter le valideur.

`POST /api/v1/establishments/{establishmentId}/payment-changes/{changeId}/approval` : permission `can_payment_change_review`, corps `{"comment":null}` (1000 caractères maximum). L’opération est revérifiée et exécutée dans la même transaction ; si la situation a changé, l’erreur de l’opération est renvoyée et la demande reste en attente.

`POST /api/v1/establishments/{establishmentId}/payment-changes/{changeId}/rejection` : même permission, `comment` obligatoire. Une demande déjà traitée renvoie `409`. L’auteur peut refuser, donc retirer, sa propre demande s’il dispose de cette permission.

#### Régler la double validation

`GET /api/v1/establishments/{establishmentId}/payment-changes/settings` : permission `can_payment_change_read`. `PUT` sur la même route : permission `can_payment_change_settings_update`.

```json
{"approvalRequired":true,"delegateEmployeeId":"88888888-8888-4888-8888-888888888888"}
```

Réponse `200` : `approvalRequired` (défaut `true`), `delegateEmployeeId`, `delegateName`. Le délégué est un employé actif de l’école disposant d’un compte (`400` sinon, `404` hors de l’école). Il reçoit nommément `can_payment_change_read` et `can_payment_change_review` dans cette école, sans pouvoir les attribuer ; `delegateEmployeeId` à `null` les retire. L’administrateur garde toujours son droit de valider.

### Encaissement par type de frais

Point d’entrée unique de la caisse. Le contrat destiné au client web, avec le parcours complet, est dans [docs/contrat-api-encaissements.md](docs/contrat-api-encaissements.md).

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/fee-collections/form`

Permissions `can_payment_record` et `can_tuition_read`. Sans écriture. Paramètres : `feeTypeId` obligatoire ; `studentId`, `schoolClassId` (classe envisagée avant inscription) et `paymentPlanId` facultatifs.

Réponse `200` : type de frais, `nextStep`, `studentCreationAllowed` (préinscription et inscription), `descriptionRequired`, `customFeeAllowed` (type `AUTRES` et élève inscrit), `studentId`, `enrollmentId`, `schoolClassId` et `options`. `nextStep` vaut `IDENTIFY_STUDENT` sans élève, `ENROLL_STUDENT` si une inscription active est nécessaire, `COLLECT` sinon. Une créance déjà ouverte est réglable avant l’inscription ; sans créance, seule la préinscription l’est.

Chaque option expose `feeId`, `chargeId` (`null` avant le premier versement), `name`, `description`, `currency`, `allowedPlans`, `selectedPlanId`, `selectionRequired`, `gross`, `discount`, `net`, `paid`, `balance`, `expectedAmount`, `partialPaymentPolicy`, `discountProposal`, `installments` restantes et `paymentEligibility`. Avec plusieurs modèles dont aucun défaut ne l’emporte, `selectionRequired=true` et les montants calculés sont `null`. `expectedAmount` est le reste de la plus proche échéance non soldée, ou le minimum d’inscription encore dû s’il est plus faible.

Une créance ouverte reste adaptable tant qu’elle n’a reçu aucun versement ni aucune décision (remise, report, rééchelonnement) : `allowedPlans` liste alors son modèle actuel et les modèles applicables à l’élève, y compris ceux créés après elle, sauf les modèles récurrents. `paymentPlanId` simule l’un d’eux ; sans modèle actuel, le modèle par défaut est retenu. La consultation n’enregistre rien. Après un premier versement, la créance garde ses conditions et `allowedPlans` se limite à son modèle.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/fee-collections/charges`

Requiert `can_enrollment_create` et la fonctionnalité `TUITION`. Rend dus, sans encaissement, les frais configurés d’un élève pas encore inscrit : il apparaît alors parmi les soldes à régler. L’écran d’inscription l’appelle dès la création de l’élève, puis au choix de la classe.

Corps : `{"studentId":"<uuid-eleve>","schoolClassId":"<uuid-classe>"}`. `studentId` est obligatoire ; sans `schoolClassId`, seuls les frais communs à l’école ou propres à l’élève s’appliquent. Tous les frais actifs applicables sont retenus, quel que soit leur type, sauf ceux dont le montant ou les conditions dépendent de l’inscription : modèle récurrent, ou modèle propre à une classe que le frais seul ne détermine pas. Réponse `200 OK` : `{"chargesCreated":2}` ; `0` si l’élève est déjà inscrit ou s’il n’y a rien à ouvrir. L’appel peut être répété sans doublon.

Si `schoolClassId` change, les créances de l’ancienne classe sans échéancier ni versement sont supprimées ; une créance déjà engagée est conservée et aucun frais de classe du même type n’est ajouté. L’inscription applique le même nettoyage, puis réutilise les créances ouvertes.

Erreurs : corps invalide : `400` ; JWT absent : `401` ; permission, licence ou périmètre insuffisant : `403` ; élève ou année introuvable : `404`.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/fee-collections`

Permission `can_payment_record`, plus `can_tuition_create` avec `otherFee` et `can_payment_schedule_override` avec `derogationReason`. En-tête `Idempotency-Key` obligatoire. Corps : `studentId`, `feeTypeId`, exactement un de `feeId` ou `otherFee` (`description`, `amount`, `currency`, `dueDate` facultative), `schoolClassId` et `paymentPlanId` facultatifs, `amount`, `paymentMethodCode`, `reference` (120), `description` (500, obligatoire pour `OTHER`), `applyProposedDiscount`, `derogationReason` (1000).

```json
{"studentId":"66666666-6666-4666-8666-666666666666","feeTypeId":"44444444-4444-4444-8444-444444444444","feeId":"55555555-5555-4555-8555-555555555555","amount":100000,"paymentMethodCode":"CASH"}
```

Réponse `201` : `feeId`, `chargeId`, `discount`, `net`, `totalPaid`, `balance`, `payment` (avec `receiptNumber`). La créance manquante, son échéancier, le frais « Autres », la remise et le paiement sont enregistrés dans une seule transaction.

| Statut | `code` | Cause |
|---|---|---|
| `400` | `FEE_DESCRIPTION_REQUIRED` | Frais « Autres » sans description |
| `400` | `PAYMENT_DESCRIPTION_REQUIRED` | Moyen `OTHER` sans description |
| `409` | `PARTIAL_PAYMENT_REFUSED` | Montant inférieur à `expectedAmount`, sans dérogation possible |
| `409` | `PAYMENT_DEROGATION_REQUIRED` | Montant inférieur à `expectedAmount`, motif requis |
| `409` | `INSTALLMENT_ORDER_DEROGATION_REQUIRED` | Tranche désignée alors qu’une précédente n’est pas soldée, motif requis |
| `409` | `DISCOUNT_DEROGATION_REQUIRED` | Remise soumise à dérogation ; `discountAmount` indiqué |
| `409` | `ENROLLMENT_REQUIRED` | Inscription active nécessaire |
| `409` | `PAYMENT_ORDER_BLOCKED` | Frais prioritaires à régler avant |

`paymentPlanId` différent du modèle d’une créance ouverte : si elle est encore adaptable, son échéancier est remplacé avant le versement et l’événement `PLAN_CHANGED` est tracé ; sinon `409`. Omis, la créance garde ses conditions. Le versement règle les tranches dans l’ordre des échéances : pour encaisser une ou plusieurs tranches, envoyer leur cumul dans `amount`.

`installmentOrders` (facultatif, 500 maximum) désigne les tranches à régler par leur `order` du formulaire, par exemple `[1]` pour la deuxième seulement. Si une tranche antérieure reste impayée, `derogationReason` est obligatoire quel que soit `partialPaymentPolicy` ; l’événement `INSTALLMENT_ORDER_DEROGATION` conserve le motif, l’auteur et l’échéancier avant/après. Le montant attendu devient le reste de la première tranche désignée. Un montant supérieur au total des tranches désignées, ou une tranche déjà soldée, donne `409`. La tranche antérieure reste due à sa date. La caisse sans `can_payment_schedule_override` envoie le même corps comme demande de double validation.

`derogationReason` vaut aussi accord lorsque la créance à créer comporte un report soumis à approbation.

Une dérogation de versement est tracée dans les événements de l’échéancier sous `PARTIAL_PAYMENT_DEROGATION`, avec motif et auteur.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payment-installments`

Permission `can_payment_schedule_read`. Filtres facultatifs : `studentId`, `schoolClassId`, `feeTypeId`, `from`, `to` (dates ISO inclusives), `status`, `overdueOnly` (défaut `false`). Pagination : `page` (défaut `0`, positif ou nul), `size` (défaut `50`, 1–100). Réponse `200` : tableau trié par date (dates en attente d’ancre en dernier), puis identifiant. Filtres appliqués avant pagination.

Chaque élément expose `installment` (identifiant, créance/élève/établissement, ordre, libellé, montant initial, montant courant, montant net payé, date, grâce, caractère obligatoire, acompte, report, cycle de vie, date de règlement complet), `remaining`, `status`, `overdue`. Les statuts sont `PENDING`, `PARTIALLY_PAID`, `PAID`, `CANCELLED`, `WAIVED`. Le filtre `OVERDUE` ou `overdueOnly=true` sélectionne séparément les échéances dont la grâce est expirée et le solde positif. Une échéance peut donc rester `PARTIALLY_PAID` avec `overdue:true`. Une plage inversée ou un statut inconnu donne `400`.

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/financial-summary`

Permission `can_payment_schedule_read`. Aucun corps. Réponse `200` : `studentId`, `academicYearId`, `schedules`, `totals`, `payments`, `reversals`, `credits`. Les totaux sont séparés par devise : `gross`, `discount`, `net`, `paid` (après corrections), `remaining`, `currentlyDue`, `futureAmount`, `credit`. Le crédit est propre à l’élève et à l’établissement, toutes années confondues ; les créances et paiements du dossier sont filtrés sur l’année demandée.

Chaque échéancier expose sa configuration figée, le net, le montant payé, le solde, l’exigible à la date locale de l’école, le futur et ses échéances. Une échéance sans ancre connue n’est pas encore exigible. Les reports ne sont pas confondus avec le retard ; la grâce affecte le retard, pas la date d’exigibilité.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/payment-batches`

Permission `can_payment_record`. En-tête `Idempotency-Key` obligatoire. Corps : `amount` positif, `currency` (3 lettres), `paymentMethodCode` actif, `reference` facultative (120 caractères), `acceptOverpayment` (défaut `false`), `useCredit` (défaut `false`), `allocations` facultatif (500 maximum).

```json
{"amount":150000,"currency":"XAF","paymentMethodCode":"CASH","reference":"Caisse 42"}
```

Sans affectation, le versement est ventilé sur les échéances non soldées de l’année, par ancienneté, y compris les futures. Un paiement partiel est permis lorsque le modèle de chaque créance l’accepte ; `derogationReason` (1000 caractères, `can_payment_schedule_override`) lève une exigence de dérogation, jamais un refus. L’utilisation d’un crédit n’est pas soumise à cette règle. Pour affecter manuellement, fournir `allocations:[{"installmentId":"...","amount":75000}]` ; `can_payment_allocate` est alors également exigée. Les identifiants doivent être uniques et appartenir aux créances de cet élève, de cette année et de cette devise.

Réponse `201` : `id`, `receiptNumber` du lot, `receivedAmount`, `appliedAmount`, `creditedAmount`, `currency`, `fromCredit`, `payments` (reçus par créance). Une même transaction peut régler plusieurs échéances et plusieurs créances. Un dépassement de solde est refusé avec `409`, sauf acceptation explicite du trop-perçu : la part non affectée devient un crédit traçable. `useCredit:true` utilise le crédit existant dans la même devise, sans nouveau règlement en caisse et sans `paymentMethodCode` externe. Un crédit insuffisant ou un trop-perçu à partir de crédit est refusé.

L’endpoint historique `POST .../students/{studentId}/tuition-fees/{chargeId}/payments` continue de fonctionner, alimente les affectations automatiquement et accepte désormais `Idempotency-Key` facultatif. Sans clé, les garanties historiques de solde/verrou restent appliquées ; une reprise réseau idempotente nécessite la clé. Les paiements gardent une copie du montant de créance et du solde au moment du reçu : un remboursement, une remise ou une annulation ultérieurs ne réécrivent pas les reçus.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/payment-schedules/{chargeId}/adjustments`

Permissions `can_payment_schedule_update` et, pour `DISCOUNT`, `WAIVE`, `CANCEL`, `can_payment_schedule_override`. En-tête `Idempotency-Key` obligatoire. `reason` non vide (1000 caractères maximum) est toujours requis. Réponse `200` : échéancier actualisé, avec détail des échéances et totaux.

| `kind` | Autres champs | Effet |
|---|---|---|
| `DEFER` | `installmentId`, `dueOn`, `graceDays` (0–365, défaut 0) | Reporte une échéance active non soldée, sans avancer sa date ; conserve la date antérieure dans l’événement |
| `RESCHEDULE` | `installments:[{label,amount,dueOn,graceDays}]` (1–500) | Remplace exactement le restant dû ; les fractions déjà payées et leurs affectations sont conservées |
| `DISCOUNT` | `discountAmount` | Fixe la remise cumulée ; ne peut pas augmenter une dette précédemment réduite ni descendre sous le montant déjà payé |
| `WAIVE` | aucun | Exonère le restant dû et conserve les montants déjà réglés |
| `CANCEL` | aucun | Annule le restant dû de cette créance ; cette action seule n’annule pas l’inscription administrative |

Un solde incohérent, une réduction supérieure à ce qui reste ou une opération sur un échéancier déjà clos donne `409`. Les paiements ne sont jamais supprimés. Les anciens items d’un rééchelonnement restent consultables et portent le cycle `RESCHEDULED` (statut de règlement présenté `CANCELLED`).

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments/{paymentId}/reversals`

Permission `can_payment_refund`. En-tête `Idempotency-Key` obligatoire. Corps `{"amount":25000,"kind":"REFUND","reason":"Restitution autorisée"}` ; `kind` vaut `REFUND` ou `VOID`. Réponse `201` : `reversal` avec identifiant, paiement/créance/élève/établissement, montant, type, motif, auteur et date.

La correction ne peut pas dépasser la partie du paiement non déjà corrigée (`409`). Elle est ventilée sur ses affectations et diminue le montant net payé. Elle rouvre le solde correspondant d’un échéancier actif, y compris après rééchelonnement. Une obligation annulée/exonérée reste close ; sa part remboursée n’est pas refacturée. Un règlement provenant du crédit retourne au crédit de l’élève, au lieu de créer une sortie de caisse fictive. Le paiement et les montants de son reçu restent identiques ; le reçu signale la correction par `reversedAmount`.

### `POST /api/v1/establishments/{establishmentId}/students/{studentId}/credit-refunds`

Permission `can_payment_refund`. En-tête `Idempotency-Key` obligatoire. Corps `{"amount":25000,"currency":"XAF","reason":"Restitution du trop-perçu"}`. Réponse `201` : `credit`, écriture de restitution négative avec reçu `CRF-...`, motif, auteur, date. Montant supérieur au crédit disponible : `409`. Aucun paiement de créance n’est effacé.

### `POST /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/enrollments/{enrollmentId}/cancellation`

Permissions `can_enrollment_cancel` et `can_payment_schedule_override`. En-tête `Idempotency-Key` obligatoire. Corps `{"reason":"Départ de l’élève"}`. Réponse `200` : `enrollment` (`status:CANCELLED`, `cancelledAt`, `cancelledBy`, `cancellationReason`) et `schedules` corrigés. Ferme les soldes non réglés dans une transaction, conserve les paiements, libère la capacité occupée et retire l’inscription des listes opérationnelles de classe. L’historique annuel conserve la ligne annulée. Aucun remboursement n’est déclenché automatiquement ; il doit être enregistré séparément. Une inscription déjà annulée avec une nouvelle clé donne `409` ; une reprise avec la clé d’origine rejoue la réponse. L’élève peut être réinscrit la même année par `POST .../enrollments` : une nouvelle inscription est créée et l’ancienne reste consultable avec son motif. Les soldes fermés par l’annulation sont rouverts, déduction faite des paiements conservés, avec un événement `REOPENED` ; une créance annulée ou exonérée à la main reste close. Le minimum exigé à l’inscription tient compte de ce qui est déjà payé. Une seconde inscription active reste refusée (`409`).

### `GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/students/{studentId}/payment-schedules/{chargeId}/events`

Permission `can_payment_schedule_read`. Réponse `200` : `events`, triés par date/identifiant, avec `id`, `chargeId`, `kind`, `reason`, `beforeJson`, `afterJson`, `createdBy`, `createdAt`. Les copies avant/après contiennent la configuration et les échéances ; la génération initiale conserve également la décision individuelle (remise, report approuvé, minimum dérogatoire). Les nouvelles versions tarifaires n’altèrent pas ces copies.

### `GET /api/v1/establishments/{establishmentId}/payment-reminder-settings`

Permission `can_payment_schedule_read`. Réponse `200` : `settings` avec `establishmentId`, `enabled`, `daysBefore`, `repeatDays`, `zoneId`. Sans configuration : rappels actifs, anticipation 7 jours, fréquence 7 jours, fuseau `UTC`.

### `PUT /api/v1/establishments/{establishmentId}/payment-reminder-settings`

Permission `can_payment_reminder_update`. Corps complet `{"enabled":true,"daysBefore":7,"repeatDays":7,"zoneId":"Africa/Douala"}`. Anticipation 0–90 jours, répétition 1–365 jours, fuseau IANA valide. Réponse `200` avec `settings`. Configuration propre à chaque établissement ; une licence `TUITION` active et un établissement actif sont également contrôlés par le traitement des rappels.

Le traitement crée des notifications internes avant la date limite et après expiration de la grâce, sans pénalités automatiques. Les doublons sont empêchés par échéance/type/jour, y compris avec plusieurs instances applicatives. Les paramètres serveur `app.tuition.reminders.interval-ms` et `initial-delay-ms` valent respectivement 3600000 et 60000 par défaut. Aucun SMS ni courriel n’est envoyé automatiquement par ce traitement.

### `GET /api/v1/establishments/{establishmentId}/payment-notifications`

Permission `can_payment_schedule_read`. `page` (défaut 0) et `size` (défaut 50, 1–100). Réponse `200` : `notifications`, triées de la plus récente à la plus ancienne, avec identifiant, échéance/élève/établissement, nom actuel de l’élève (`studentName`), type `DUE_SOON` ou `OVERDUE`, jour, message et horodatage. L’administration dispose ainsi des mêmes alertes de retard.

### `GET /api/v1/guardian/payment-notifications`

Permission `can_guardian_read_children`. Même pagination et même réponse. `studentId` (UUID, facultatif) limite la liste à un enfant ; un élève non lié au compte donne une liste vide. Chaque notification est limitée aux enfants actuellement liés au compte authentifié, aux établissements/élèves/tuteurs actifs et aux écoles où les fonctionnalités `PARENT_PORTAL` et `TUITION` sont toutes deux accessibles (licence active et module non coupé). Ce filtre s’applique avant la pagination ; tri du plus récent au plus ancien, puis par identifiant. Retirer le lien parent-enfant retire immédiatement la notification de cette liste. Cette route ne demande ni identifiant de parent ni droit de gestion financière.

### Migration et compatibilité V23

V23 conserve les identifiants, montants, dates et reçus historiques. Chaque créance est reprise en un échéancier historique d’une tranche, et chaque paiement préexistant est affecté à cette tranche. Aucun nouveau frais, impayé ou paiement n’est inventé. Les copies de reçus sont initialisées avec leur montant et solde historiques. Les nouvelles réductions, annulations, échéances et écritures compensatrices alimentent les soldes et le dashboard ; les montants déjà versés restent consultables dans leur forme d’origine. Le règlement, le retard, le report et la clôture restent des dimensions distinctes.

## Ordre facultatif de paiement des types de frais (V24)

### `GET /api/v1/establishments/{establishmentId}/tuition-fee-types/payment-order`

Consulte la configuration courante, commune aux années de l’établissement. `establishmentId` est un UUID obligatoire. Aucun corps ni paramètre de requête. Nécessite `can_tuition_fee_type_read`, un rattachement autorisé à l’établissement et la licence `TUITION`. Réponse `200` :

```json
{
  "enabled": false,
  "mode": "FULL_PAYMENT",
  "version": 0,
  "feeTypes": [
    {"feeTypeId":"11111111-1111-1111-1111-111111111111","name":"Préinscription","priority":1,"blocking":false},
    {"feeTypeId":"22222222-2222-2222-2222-222222222222","name":"Inscription","priority":2,"blocking":true}
  ]
}
```

`enabled` vaut `false` par défaut, y compris après migration d’un établissement existant. `feeTypes` contient tous les types actifs, dans l’ordre des rangs. Les rangs sont positifs ; les nouveaux types sont ajoutés en fin de catalogue. Le caractère bloquant est distinct du minimum obligatoire ou différé d’un règlement à l’inscription. Les types système conservent leurs identifiants, codes et libellés protégés, mais leur priorité et leur caractère bloquant sont configurables.

### `PUT /api/v1/establishments/{establishmentId}/tuition-fee-types/payment-order`

Remplace atomiquement la configuration. Nécessite `can_tuition_fee_type_update`, le rattachement autorisé et `TUITION`. Le client confirme explicitement le changement dans son interface avant envoi. Les quatre propriétés du corps sont obligatoires :

```json
{
  "enabled": true,
  "mode": "DUE_INSTALLMENTS",
  "version": 0,
  "feeTypes": [
    {"feeTypeId":"11111111-1111-1111-1111-111111111111","blocking":false},
    {"feeTypeId":"22222222-2222-2222-2222-222222222222","blocking":true}
  ]
}
```

L’ordre du tableau définit les rangs `1..n`. Chaque type actif de cet établissement doit apparaître exactement une fois ; aucune référence d’un autre établissement, doublon ou omission n’est accepté. Tableau limité à 1 000 entrées. `version` est la version non négative obtenue en lecture ; elle augmente à chaque enregistrement. Un changement concurrent exige de relire la configuration avant de soumettre de nouveau. La réponse `200` a le même format que le GET, avec la nouvelle version. L’auteur et la date de modification sont conservés.

Modes autorisés :

- `FULL_PAYMENT` : tous les frais bloquants applicables de rang strictement inférieur doivent être intégralement réglés, après remise et exonération.
- `DUE_INSTALLMENTS` : seules les échéances actives déjà exigibles de ces frais doivent être intégralement réglées, selon la date locale définie par les réglages financiers existants. `dueOn <= aujourd’hui` est inclusif. Le délai de grâce ne repousse pas l’exigibilité ; un report explicite la repousse. Une échéance sans date, en attente d’acompte, n’est pas encore exigible.

Désactiver l’ordre autorise de nouveau les paiements dans n’importe quel ordre et conserve la configuration préparée. Les modifications concernent les validations suivantes, y compris pour les créances déjà existantes ; les versements et reçus passés restent inchangés.

Erreurs des deux routes : `400` UUID/corps/mode invalide, catalogue incomplet ou étranger ; `401` non authentifié ; `403` permission, licence ou périmètre refusé ; `404` établissement absent du périmètre autorisé ; `409` version de configuration périmée (PUT).

### Paiements et décisions de blocage

La validation est imposée côté serveur dans `TuitionPaymentRecorder` pour les routes existantes : paiement simple avec ou sans `Idempotency-Key`, `payment-batches` automatique ou manuel, utilisation de crédits et paiements inclus dans une inscription. Aucun paramètre client ne permet de contourner cette règle. Les opérations groupées et l’inscription traitent les types selon leur priorité, même si les affectations sont envoyées dans l’ordre inverse. Les prérequis peuvent être réglés dans la même transaction avant les frais suivants. Tout échec annule l’intégralité de la tentative ; la clé d’idempotence peut être réutilisée après correction si aucune opération n’a été enregistrée.

Les prérequis portent exclusivement sur les créances de l’élève et de l’année demandés. Un type non bloquant, un frais non applicable (aucune créance), annulé, intégralement exonéré ou soldé ne bloque pas. Un paiement partiel laisse le prérequis actif jusqu’au règlement complet du montant exigé dans le mode choisi. Les remises réduisent le montant net ; les acomptes sont comptés une seule fois dans les allocations. Les reports et rééchelonnements utilisent les échéances individuelles actuelles. Les remboursements/annulations compensatoires diminuent les paiements nets et peuvent rétablir un blocage. Les obligations annulées ou exonérées ne sont pas réactivées par un remboursement.

Une tentative interdite renvoie `409 application/problem+json` avec le code stable et les montants par devise :

```json
{
  "status": 409,
  "detail": "Réglez les frais bloquants précédents avant ce paiement.",
  "code": "PAYMENT_ORDER_BLOCKED",
  "mode": "DUE_INSTALLMENTS",
  "blockingFees": [{
    "chargeId":"33333333-3333-3333-3333-333333333333",
    "feeId":"44444444-4444-4444-4444-444444444444",
    "feeTypeId":"22222222-2222-2222-2222-222222222222",
    "name":"Inscription", "priority":2,
    "remainingDue":25000.00, "remainingTotal":75000.00, "currency":"XAF"
  }]
}
```

`remainingDue` est le montant à régler pour satisfaire ce prérequis ; `remainingTotal` est le solde net total du frais. Les blocages sont triés par rang puis identifiant de créance, sans additionner des devises différentes.

Les réponses existantes de `GET .../tuition-fee-types` ajoutent `paymentPriority`, `paymentBlocking` et `certificateRequired`. Les listes de frais sont triées par priorité lorsque la fonction est activée. Les réponses des listes de créances élève, impayés, frais du portail tuteur et chaque échéancier du `financial-summary` ajoutent :

```json
{"paymentEligibility":{"enabled":true,"mode":"DUE_INSTALLMENTS","priority":3,"blocked":false,"blockingFees":[]}}
```

Dans une réponse bloquée réelle, `blockingFees` contient les prérequis décrits ci-dessus ; il est vide si `blocked` vaut `false`. Avec la fonction désactivée, `enabled` et `blocked` valent `false`, et les ordres historiques des listes sont conservés. Les échéanciers restent soumis aux permissions de lecture existantes. Recharger ces vues après tout versement, remboursement ou ajustement donne les possibilités actualisées, sans calcul métier côté client.

## Coordonnées des tuteurs, Santé, paiements Autre et rapports (V25)

### Coordonnées et relation du tuteur

`POST /api/v1/establishments/{establishmentId}/students/{studentId}/guardians` conserve sa permission `can_guardian_link`, ses règles d’invitation et de réutilisation d’un compte existant. Les identifiants de chemin sont des UUID obligatoires. Le corps accepte désormais :

```json
{"firstName":"Jean","lastName":"Exemple","email":"jean@example.org","phone":"+237 600 000 000","postalAddress":"BP 123 Yaoundé","relationship":"FATHER"}
```

Les prénom/nom (1–100 caractères) et email valide (254 maximum) restent obligatoires. `phone` (40 maximum), `postalAddress` (254 maximum) et `relationship` sont facultatifs. Relations : `FATHER` (Père), `MOTHER` (Mère), `UNCLE` (Oncle), `AUNT` (Tante), `SIBLING` (Frère/sœur), `OTHER` (Autre). L’absence de relation conserve une valeur `null` ; aucune parenté n’est inventée pour les anciens liens.

Ces trois informations sont stockées sur le lien tuteur–élève : modifier le contact d’un élève n’altère pas celui d’un autre élève ou établissement, même si le compte tuteur est partagé. L’email existant demeure l’identifiant d’accès ; ce parcours ne modifie pas l’identité d’un compte réutilisé. La réponse `201` contient `guardian` avec les nouvelles propriétés et `accessStatus` inchangé. `GET .../guardians` (`can_guardian_read`) expose les mêmes champs pour l’élève concerné.

`PUT /api/v1/establishments/{establishmentId}/students/{studentId}/guardians/{guardianId}` remplace le contact et la relation de ce lien existant. Permission obligatoire `can_guardian_update`, rattachement autorisé à l’établissement et élève actif. Aucun paramètre de requête. Corps :

```json
{"phone":"+237 611 111 111","postalAddress":"BP 456","relationship":"UNCLE"}
```

Réponse `200` : `{id, firstName, lastName, email, phone, postalAddress, relationship}`. Les chaînes sont nettoyées ; chaînes blanches et valeurs absentes/nulles effacent le champ dans ce PUT de remplacement. L’email, le prénom et le nom ne changent pas ; les modifier avec le `PATCH` de la même URL. `400` : UUID, enum ou longueur invalide ; `401` : non authentifié ; `403` : permission/périmètre refusé ; `404` : établissement, élève ou lien absent du périmètre ; `409` : conflit de lien ou d’identité lors de la création. La suppression du lien conserve sa route et sa permission existantes.

### Champ Santé de l’élève

Les routes existantes `POST /api/v1/establishments/{establishmentId}/students` (`can_student_create`) et `PATCH .../students/{studentId}` (`can_student_update`) acceptent `healthNotes`, texte facultatif de 4 000 caractères maximum. Il est restitué dans `StudentResponse` en création, modification et fiche, uniquement si l’appelant a `can_student_health_read` ; il vaut `null` sinon et toujours dans les listes. Envoyer `healthNotes` en `PATCH` exige aussi cette permission (`403` sinon). V31 l’attribue aux rôles qui avaient `can_student_update`. L’interface utilise une zone multiligne.

```json
{"firstName":"Ada","lastName":"Exemple","healthNotes":"Allergie aux arachides.\nInformations utiles au personnel autorisé."}
```

En PATCH, propriété absente ou `null` : valeur conservée. Chaîne vide ou blanche : effacement (`null` en réponse). Les espaces extérieurs sont retirés, les retours à la ligne conservés. L’isolation et les permissions des fiches élèves restent appliquées. Les notes de santé ne sont pas incluses dans le nouveau rapport ni dans son export CSV. Les codes habituels restent : création `201`, modification/lecture `200`, données invalides `400`, authentification `401`, autorisation `403`, ressource étrangère ou absente `404`, conflit de fiche `409`.

### Moyen de paiement Autre et description obligatoire

Le catalogue standard comporte désormais `OTHER` (libellé initial `AUTRE`) en plus de `CASH`, `ORANGE_MONEY`, `MTN_MOBILE_MONEY`, `BANK_TRANSFER`. La migration l’ajoute aux établissements existants si le code manque ; elle ne renomme ni ne réactive un moyen `OTHER` déjà configuré. Les nouveaux établissements reçoivent les cinq moyens via le provisionnement habituel. Le catalogue et ses permissions restent inchangés.

Les corps des paiements simples, des `payment-batches` et des entrées `payments` d’une inscription ajoutent `description` (500 caractères maximum). Lorsque `paymentMethodCode` vaut `OTHER`, cette description nettoyée doit contenir au moins un caractère non blanc. La référence du paiement reste un champ distinct et ne remplace pas la description.

```json
{"amount":25000,"paymentMethodCode":"OTHER","description":"Chèque bancaire numéro 1234","reference":"DOS-2026-001"}
```

Routes concernées :

- `POST .../school-years/{academicYearId}/students/{studentId}/tuition-fees/{chargeId}/payments`, avec ou sans `Idempotency-Key` : `can_payment_record`, réponse `201`.
- `POST .../students/{studentId}/payment-batches` : `can_payment_record`, et `can_payment_allocate` pour les affectations manuelles ; clé obligatoire ; réponse `201`. La description est conservée sur chaque paiement affecté. Une utilisation de crédit conserve son mécanisme existant et ne nécessite pas de description Autre. Même un dépôt entièrement porté au crédit avec `OTHER` exige la description.
- `POST .../school-years/{academicYearId}/enrollments`, dans chaque paiement initial : droits d’inscription et d’encaissement habituels ; réponse `201`, transaction atomique.

La validation est centralisée avant l’enregistrement ; un appel direct aux API ne peut pas la contourner. Un échec annule la tentative complète. Description absente ou blanche pour `OTHER` : `400 application/problem+json`, `code: PAYMENT_DESCRIPTION_REQUIRED`, avec détail explicite. Une longueur supérieure à 500 est également refusée par la validation du corps (`400`). Les autres erreurs, licences, prérequis d’ordre de paiement et règles d’idempotence restent appliqués (`401`, `403`, `404`, `409`). Changer la description d’une requête déjà enregistrée avec la même clé provoque un conflit d’idempotence.

Les réponses de paiement, reçus JSON, paiements d’inscription et paiements du portail tuteur exposent `description`, nullable pour l’historique. Le reçu PDF et les écrans de suivi l’affichent avec le moyen de paiement. Les descriptions sont des données de chaque versement, indépendantes du libellé configurable du catalogue. Les paiements historiques ne reçoivent aucune description inventée.

### Rapports élèves et paiements

`GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/reports/students` fournit une liste paginée. Les UUID de chemin sont obligatoires. Nécessite **les trois permissions** `can_student_report_read`, `can_student_read`, `can_tuition_read`, un accès autorisé à l’établissement et la licence `TUITION`. L’année doit appartenir à cet établissement. Aucun corps de requête.

| Filtre facultatif | Effet |
|---|---|
| `schoolClassId`, `classroomId` | Classe et salle/groupe de l’inscription dans l’année |
| `studentId` | Élève précis |
| `search` | Prénom, nom ou matricule ; 100 caractères maximum ; recherche littérale insensible à la casse |
| `feeTypeId`, `feeId` | Type/motif de frais et frais précis |
| `paymentMethodCode` | Moyen de paiement, code du catalogue ; 40 caractères maximum |
| `paymentReason` | Texte contenu dans la description ou la référence du paiement ; 500 caractères maximum |
| `from`, `to` | Dates ISO `YYYY-MM-DD` des paiements, bornes inclusives dans le fuseau financier de l’établissement |
| `paymentStatus` | `UNPAID`, `PARTIALLY_PAID`, `PAID`, `OVERDUE`, `NO_FEES` |
| `page`, `size` | Page à partir de 0 ; taille 1–100, défaut 25 |

Les filtres se combinent par intersection. Les caractères `%` et `_` des recherches sont traités littéralement. Une référence appartenant à un autre établissement ne donne aucun résultat. La classe/salle concerne l’inscription annuelle ; les élèves sans inscription peuvent avoir des frais individuels et restent consultables sans filtre de classe.

Réponse `200` :

```json
{
  "content":[{"studentId":"11111111-1111-1111-1111-111111111111","studentNumber":"STU-00000001","firstName":"Ada","lastName":"Exemple","schoolClassId":"22222222-2222-2222-2222-222222222222","className":"Sixième","classroomId":"33333333-3333-3333-3333-333333333333","classroomName":"Sixième A","enrollmentStatus":"ACTIVE","chargeId":"44444444-4444-4444-4444-444444444444","feeId":"55555555-5555-5555-5555-555555555555","feeName":"Scolarité","feeTypeName":"Scolarité","currency":"XAF","amount":100000,"paid":25000,"remaining":75000,"currentlyDue":25000,"filteredPaid":25000,"paymentStatus":"PARTIALLY_PAID","overdue":false}],
  "page":0,"size":25,"totalElements":1,"totalStudents":1,
  "totals":[{"currency":"XAF","amount":100000,"paid":25000,"remaining":75000,"currentlyDue":25000,"filteredPaid":25000}]
}
```

Une ligne représente **un élève et un frais individuel**, ou un élève sans frais (`chargeId`, devise et informations du frais nulles, état `NO_FEES`). Les élèves actifs sont présents ; un élève archivé reste présent s’il possède une inscription ou des créances dans cette année. L’inscription annulée est identifiée, sans effacer les versements historiques.

`amount` est le net facturé actuel après remises/exonérations/annulations. `paid` est la somme nette des paiements après remboursements et corrections. `remaining` et `currentlyDue` utilisent les obligations et échéances actuelles. Le retard reste séparé du règlement et tient compte de la grâce. Le filtre `OVERDUE` peut donc retourner un règlement partiel.

Les filtres de moyen, description/référence et dates exigent au moins un paiement correspondant et déterminent `filteredPaid`. **Ils ne réduisent pas artificiellement les soldes globaux** des frais sélectionnés : `paid` et `remaining` conservent leur situation actuelle complète. `totals` couvre toutes les pages et sépare chaque devise ; il ne double pas les montants d’un frais payé en plusieurs versements. `totalStudents` compte les élèves distincts. L’ordre stable est nom, prénom, matricule, élève, frais et créance.

Exemple : `GET .../reports/students?schoolClassId=...&paymentMethodCode=OTHER&paymentReason=Chèque&from=2026-09-01&to=2026-12-31&paymentStatus=PARTIALLY_PAID&page=0&size=25`.

`GET .../reports/students/export` utilise les mêmes droits et filtres et renvoie `200 text/csv; charset=UTF-8`, en pièce jointe `students-finance.csv`. Le CSV utilise un BOM UTF-8, le séparateur `;`, des cellules citées et une protection contre les formules de tableur dans les textes. Les paramètres de pagination n’en limitent pas les lignes : l’export couvre l’ensemble filtré. Au-delà de 10 000 lignes, `400` exige de préciser les filtres ; aucune troncature silencieuse. Les notes de santé et les coordonnées des tuteurs ne sont pas exportées.

`GET .../reports/students/export/pdf` utilise les mêmes droits, filtres, licence `TUITION`, périmètre et plafond de 10 000 lignes que l'export CSV ; seule la mise en forme change. Renvoie `200 application/pdf`, en pièce jointe `rapport-eleves-<code>-<annee>.pdf`, avec `Cache-Control: no-store`. Les paramètres de pagination n'en limitent pas les lignes.

Le document est produit par JasperReports depuis `src/main/resources/reports/student-report.jrxml`, compilé en `.jasper` pendant la phase `compile` et embarqué dans l'application, comme le reçu de paiement. Il comporte, en A4 paysage :

- un en-tête de première page avec le nom et le code de l'établissement, l'année scolaire, la date d'édition dans le fuseau de l'établissement, l'opérateur, le périmètre (`N élève(s) — M ligne(s)`) et les filtres appliqués ;
- un tableau de 14 colonnes — matricule, élève, classe, salle, type de frais, frais, devise, facturé, payé, restant, exigible, payé filtré, état, retard — dont les en-têtes se répètent à chaque page ;
- les totaux par devise, agrégés depuis les lignes imprimées selon la même règle que la route paginée (`SUM` par devise, lignes sans devise écartées), si bien que le PDF, le JSON et le CSV concordent ;
- un pied de page rappelant la définition des colonnes, le numéro de page et que le document ne vaut pas reçu.

Les montants suivent le format français (`120 000`, avec décimales seulement si elles existent en franc CFA), `XAF` et `XOF` s’affichent `FCFA` et les codes d'état sont traduits ; un code d'état inconnu est imprimé tel quel plutôt que masqué. Un résultat vide reste un document lisible portant son en-tête et ses filtres, sans aucune ligne. Comme pour le CSV, les notes de santé et les coordonnées des tuteurs ne sont pas exportées.

`500` si le rendu échoue ; la réponse ne divulgue ni trace technique ni chemin de gabarit.

Erreurs des trois routes de rapport : `400` type/longueur/enum/date/pagination invalide, début après fin ou export trop volumineux ; `401` authentification absente ; `403` droit, licence ou périmètre refusé ; `404` établissement ou année absente du périmètre. Les permissions nouvelles sont attribuées explicitement au rôle `ESTABLISHMENT_ADMIN` par V25 ; les rôles personnalisés peuvent les recevoir via la gestion habituelle des droits.
