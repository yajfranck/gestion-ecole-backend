# Contrat API : élèves, tuteurs, import CSV, rapport PDF et certificat de scolarité

## Sommaire

1. [Créer un élève avec sa date de naissance](#1-créer-un-élève-avec-sa-date-de-naissance)
2. [Importer des élèves par CSV](#2-importer-des-élèves-par-csv)
3. [Modifier un élève et son tuteur](#3-modifier-un-élève-et-son-tuteur)
4. [Télécharger le rapport PDF](#4-télécharger-le-rapport-pdf)
5. [Certificat de scolarité](#5-certificat-de-scolarité)
6. [Points d'attention CORS](#6-points-dattention-cors)

## Règles communes

- Dans ce document, `{E}` désigne `/api/v1/establishments/{establishmentId}`.
- En-tête obligatoire : `Authorization: Bearer <accessToken>`.
- Les identifiants sont des UUID, les dates sont au format `AAAA-MM-JJ` et les horodatages en UTC.
- Les erreurs métier ont la forme `{ "status", "title", "detail" }`, avec parfois un `code`. Un `400` de validation de champ peut ne pas avoir de `detail` : prévoir un message par défaut.

| Code | Signification commune |
|---|---|
| `401` | Jeton absent, invalide ou expiré |
| `403` | Permission, périmètre ou licence manquants |
| `404` | Ressource absente ou appartenant à un autre établissement |

## 1. Créer un élève avec sa date de naissance

`POST {E}/students`

Permission : `can_student_create`

```json
{
  "firstName": "Ada",
  "lastName": "Exemple",
  "dateOfBirth": "2016-02-29",
  "healthNotes": "Allergie aux arachides"
}
```

| Champ | Obligatoire | Règles |
|---|---|---|
| `firstName`, `lastName` | oui | 1 à 100 caractères, non blancs |
| `dateOfBirth` | non | `AAAA-MM-JJ`, aujourd'hui ou dans le passé |
| `healthNotes` | non | 4 000 caractères maximum |

Réponse `201 Created` :

```json
{
  "id": "11111111-1111-4111-8111-111111111111",
  "establishmentId": "22222222-2222-4222-8222-222222222222",
  "studentNumber": "STU-00000001",
  "firstName": "Ada",
  "lastName": "Exemple",
  "dateOfBirth": "2016-02-29",
  "enabled": true,
  "createdAt": "2026-12-12T09:00:00Z",
  "updatedAt": "2026-12-12T09:00:00Z",
  "healthNotes": "Allergie aux arachides"
}
```

`dateOfBirth` vaut `null` si elle n'est pas renseignée. Une date future ou invalide renvoie `400`. `studentNumber` est attribué par le serveur. `healthNotes` n'est renvoyé qu'à un appelant ayant `can_student_health_read` (sinon `null`), jamais dans les listes ; le modifier exige cette même permission.

## 2. Importer des élèves par CSV

L'import est **asynchrone** : le dépôt répond immédiatement, puis le client suit l'avancement. Il est aussi **tout ou rien** : une seule erreur annule tout le fichier.

### 2.1 Déposer le fichier

`POST {E}/school-years/{academicYearId}/student-imports`

- Corps : `multipart/form-data`, fichier dans la partie `file`
- Paramètre facultatif `deferralApprovalReason` (1 000 caractères) : approuve les reports de paiement soumis à accord ; exige `can_payment_schedule_override`
- Permissions, toutes requises : `can_student_import`, `can_student_create`, `can_enrollment_create`, `can_guardian_link`
- Licences : `STUDENT_RECORDS` et `SCHOOL_MANAGEMENT`, ainsi que `TUITION` si des frais s'appliquent

```csv
nom_eleve;prenom_eleve;date_naissance;classe;nom_tuteur;prenom_tuteur;type_tuteur;email_tuteur
Exemple;Ada;05/03/2015;Sixième A;Exemple;Hélène;Mère;helene@example.org
Modèle;Marc;;Cinquième;Modèle;Jean;Oncle;
```

| Colonne | Obligatoire | Règles |
|---|---|---|
| `nom_eleve`, `prenom_eleve` | oui | 100 caractères maximum |
| `date_naissance` | non | `JJ/MM/AAAA` ou `AAAA-MM-JJ`, aujourd'hui ou dans le passé |
| `classe` | oui | Classe (« Cinquième ») ou salle (« Sixième A »). La classe doit exister ; la salle peut être créée plus tard |
| `nom_tuteur`, `prenom_tuteur` | oui | 100 caractères maximum |
| `type_tuteur` | non | père, mère, oncle, tante, frère, sœur ou autre |
| `email_tuteur` | non | Adresse valide, 254 caractères maximum ; sans elle, pas d'accès au portail |

Limites : 500 élèves et 1 Mo par fichier. Séparateur `;`, `,` ou tabulation. Une colonne inconnue est refusée.

| Réponse | Signification |
|---|---|
| `202` | Fichier accepté. Même corps qu'en 2.2, avec `status: "PENDING"` ; utiliser `id` pour le suivi |
| `400` | Fichier ou colonnes incorrects ; afficher `detail` s'il est présent |
| `413` | Fichier de plus de 10 Mo |

Effets d'un import réussi :

- chaque élève est créé, inscrit dans l'année scolaire et lié à son tuteur ;
- les frais applicables sont créés et restent dus, sans paiement immédiat ;
- un tuteur avec e-mail mais sans compte reçoit une invitation.

Un élève déjà enregistré avec les mêmes nom, prénom et date de naissance est refusé.

#### Élèves sans salle

Une salle absente ne bloque pas l'import : l'élève est inscrit dans sa classe, sans salle (`classroomId: null`), dans ces cas :

- la classe n'a pas encore de salle, ou la salle indiquée n'existe pas encore (« Sixième C ») ;
- la classe a plusieurs salles et la ligne n'indique que la classe ;
- la salle indiquée est pleine.

`withoutClassroomCount` donne le nombre d'élèves concernés.

Pour les affecter ensuite : créer la salle, repérer les inscriptions dont `classroomId` vaut `null` avec `GET {E}/school-years/{academicYearId}/enrollments`, puis appeler `PATCH {E}/school-years/{academicYearId}/enrollments/{enrollmentId}` avec `{"classroomId": "<uuid-salle>"}` (permission `can_enrollment_update`). Tant qu'un élève n'a pas de salle, l'appel des présences ne peut pas être enregistré pour lui.

Une classe inconnue reste une erreur, car elle détermine les frais de l'élève. Après le nom de la classe, seul un groupe de 3 caractères au plus est considéré comme une salle future : « Sixième bilingue » est refusé si cette classe n'existe pas.

### 2.2 Suivre l'import

`GET {E}/school-years/{academicYearId}/student-imports/{importId}`

Permission : `can_student_import`

À interroger toutes les 2 secondes jusqu'à `COMPLETED` ou `FAILED`. Réponse `200 OK` :

```json
{
  "id": "33333333-3333-4333-8333-333333333333",
  "establishmentId": "22222222-2222-4222-8222-222222222222",
  "academicYearId": "44444444-4444-4444-8444-444444444444",
  "status": "FAILED",
  "totalRows": 2,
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
    {
      "line": 3,
      "column": "classe",
      "code": "UNKNOWN_CLASS",
      "message": "Classe introuvable dans l’établissement"
    }
  ]
}
```

`startedAt`, `finishedAt` et `failureCode` peuvent être `null`. `line` est le numéro de ligne dans le fichier, en-tête compris. `column` vaut `null` si l'erreur concerne toute la ligne.

| `status` | Signification |
|---|---|
| `PENDING` | En attente |
| `PROCESSING` | En cours |
| `COMPLETED` | Tous les élèves sont enregistrés |
| `FAILED` | Aucun élève n'est enregistré ; voir `failureCode` |

| `failureCode` | Signification |
|---|---|
| `INVALID_ROWS` | Lignes à corriger, détaillées dans `errors` |
| `ACCESS_DENIED` | Accès, licence ou ressource manquants à l'exécution |
| `INTERRUPTED` | Arrêt du serveur ; déposer à nouveau le fichier |
| `INTERNAL_ERROR` | Erreur inattendue |

| `errors[].code` | Signification |
|---|---|
| `REQUIRED` | Valeur obligatoire absente |
| `INVALID_VALUE` | Date, e-mail, type de tuteur ou longueur invalide |
| `TOO_MANY_COLUMNS` | Plus de valeurs que de colonnes |
| `UNKNOWN_CLASS` | Classe introuvable |
| `AMBIGUOUS_CLASS` | Plusieurs classes correspondent |
| `DUPLICATE_IN_FILE` | Élève présent deux fois dans le fichier |
| `STUDENT_ALREADY_EXISTS` | Élève déjà enregistré dans l'établissement |
| `GUARDIAN_CONFLICT` | E-mail du tuteur en conflit avec un autre tuteur ou compte |
| `PAYMENT_PLAN_CONFLICT` | Modalité de paiement à choisir ou à approuver manuellement |

`CLASSROOM_REQUIRED`, `CLASS_WITHOUT_CLASSROOM` et `CLASSROOM_FULL` ne sont plus produits ; ils peuvent encore apparaître dans d'anciens imports.

`failedInvitationCount` peut encore évoluer juste après `COMPLETED`, car les e-mails partent une fois les élèves enregistrés.

## 3. Modifier un élève et son tuteur

Pour les deux `PATCH`, il faut au moins un champ ; un champ absent ou `null` garde sa valeur.

### 3.1 Modifier l'élève

`PATCH {E}/students/{studentId}`

Permission : `can_student_update`

```json
{
  "firstName": "Ada",
  "lastName": "Exemple",
  "dateOfBirth": "2015-03-01",
  "healthNotes": ""
}
```

- Les règles des champs sont celles de la création.
- `healthNotes: ""` efface les notes.
- La date de naissance peut être corrigée, mais pas effacée.
- `studentNumber` n'est pas modifiable.

Réponse `200 OK` : la fiche élève, au format de la section 1.

### 3.2 Lire les tuteurs de l'élève

`GET {E}/students/{studentId}/guardians`

Permission : `can_guardian_read`

Réponse `200 OK` : tableau de tuteurs au format de la réponse 3.3. L'`id` de chaque tuteur sert de `guardianId`.

### 3.3 Modifier le tuteur

`PATCH {E}/students/{studentId}/guardians/{guardianId}`

Permission : `can_guardian_update`

```json
{
  "firstName": "Hélène",
  "lastName": "Exemple",
  "email": "helene@example.org",
  "phone": "+237 600 000 000",
  "postalAddress": "BP 123 Yaoundé",
  "relationship": "MOTHER"
}
```

| Champ | Portée | Règles |
|---|---|---|
| `firstName`, `lastName` | Tous ses enfants | 1 à 100 caractères, non blancs |
| `email` | Tous ses enfants | Adresse valide, 254 caractères maximum ; ne peut pas être effacé |
| `phone` | Cet élève | 40 caractères maximum ; `""` efface |
| `postalAddress` | Cet élève | 254 caractères maximum ; `""` efface |
| `relationship` | Cet élève | `FATHER`, `MOTHER`, `UNCLE`, `AUNT`, `SIBLING` ou `OTHER` |

Un nouvel e-mail annule les invitations précédentes et en envoie une à la nouvelle adresse.

Réponse `200 OK` :

```json
{
  "id": "55555555-5555-4555-8555-555555555555",
  "firstName": "Hélène",
  "lastName": "Exemple",
  "email": "helene@example.org",
  "phone": "+237 600 000 000",
  "postalAddress": "BP 123 Yaoundé",
  "relationship": "MOTHER",
  "accountActive": false
}
```

`email`, `phone`, `postalAddress` et `relationship` peuvent être `null`.

Une modification refusée renvoie `409` avec un `code`, sans rien enregistrer :

| `code` | Message à afficher |
|---|---|
| `GUARDIAN_EMAIL_LOCKED` | Ce tuteur a un compte : son e-mail est son identifiant de connexion |
| `GUARDIAN_EMAIL_IN_USE` | Cette adresse appartient à un autre tuteur ou compte |
| `GUARDIAN_SHARED` | Ce tuteur a un enfant dans une autre école : son nom et son e-mail sont bloqués |

Pour renvoyer l'e-mail d'activation d'un tuteur dont `accountActive` vaut `false` : `POST {E}/students/{studentId}/guardians/{guardianId}/invitation`, permission `can_guardian_link`, sans corps. Réponse `200` au format de la section 3.4.

### 3.4 Remplacer le tuteur par une autre personne

1. `DELETE {E}/students/{studentId}/guardians/{guardianId}`, permission `can_guardian_unlink`. Réponse `204`.
2. `POST {E}/students/{studentId}/guardians`, permission `can_guardian_link`. Le corps a les mêmes champs qu'en 3.3 ; `firstName`, `lastName` et `email` sont obligatoires. Réponse `201` :

```json
{
  "guardian": {
    "id": "66666666-6666-4666-8666-666666666666",
    "firstName": "Jean",
    "lastName": "Modèle",
    "email": "jean@example.org",
    "phone": null,
    "postalAddress": null,
    "relationship": "UNCLE"
  },
  "accessStatus": "INVITATION_SENT"
}
```

`accessStatus` vaut `INVITATION_SENT` ou `ACCESS_ALREADY_ACTIVE`. Ne pas renommer l'ancien tuteur : sa fiche est commune à tous ses enfants.

## 4. Télécharger le rapport PDF

`GET {E}/school-years/{academicYearId}/reports/students/export/pdf`

- Permissions, toutes requises : `can_student_report_read`, `can_student_read`, `can_tuition_read`
- Licence : `TUITION`

Les filtres sont facultatifs et se combinent :

| Paramètre | Règles |
|---|---|
| `schoolClassId`, `classroomId`, `studentId`, `feeTypeId`, `feeId` | UUID |
| `search` | Nom, prénom ou matricule, 100 caractères maximum |
| `paymentMethodCode` | Par exemple `CASH`, 40 caractères maximum |
| `paymentReason` | Description ou référence du paiement, 500 caractères maximum |
| `paymentStatus` | `UNPAID`, `PARTIALLY_PAID`, `PAID`, `OVERDUE` ou `NO_FEES` |
| `from`, `to` | Dates de paiement incluses, `from` ≤ `to` |

Ne pas envoyer de paramètre texte vide (`search=`) : il renvoie `400`.

```http
GET /api/v1/establishments/{establishmentId}/school-years/{academicYearId}/reports/students/export/pdf?paymentStatus=UNPAID&from=2026-09-01&to=2026-12-31
```

Réponse `200 OK` : contenu binaire `application/pdf`, nommé `rapport-eleves-<code>-<annee>.pdf`. Le PDF contient toutes les lignes filtrées, sans pagination. S'il n'y en a aucune, il reste valide.

| Erreur | Cause |
|---|---|
| `400` | Filtre invalide ou plus de 10 000 lignes |
| `500` | Échec de génération du PDF |

Exemple Angular :

```ts
this.http.get(url, { params, responseType: 'blob' })
```

Avec `responseType: 'blob'`, le corps des erreurs arrive aussi en `Blob`. Le lire avec `await error.error.text()` avant d'en extraire `detail`.

Les mêmes filtres et permissions s'appliquent aux autres formats :

- `GET {E}/school-years/{academicYearId}/reports/students` : JSON paginé (`page` à partir de 0, `size` de 1 à 100, 25 par défaut)
- `GET {E}/school-years/{academicYearId}/reports/students/export` : CSV

## 5. Certificat de scolarité

### 5.1 Télécharger le PDF

`GET {E}/school-years/{academicYearId}/students/{studentId}/enrollment-certificate/pdf`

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
| `500` | Échec de génération du PDF |

Comme pour le rapport PDF, utiliser `responseType: 'blob'`.

### 5.2 Envoyer par e-mail au tuteur

`POST {E}/school-years/{academicYearId}/students/{studentId}/enrollment-certificate/email`

Permission : `can_enrollment_certificate_send`. Mêmes licences que le téléchargement.

Le corps est facultatif. Sans corps, ou avec une liste vide, le certificat part à **tous les tuteurs liés** à l'élève. Pour choisir les destinataires (20 maximum) :

```json
{ "guardianIds": ["55555555-5555-4555-8555-555555555555"] }
```

Les identifiants viennent de `GET .../students/{studentId}/guardians`. Il n'est pas possible d'envoyer le certificat à une adresse libre. Chaque tuteur reçoit un message séparé, avec le PDF en pièce jointe.

Le PDF envoyé porte en plus la mention « Fait le 12 décembre 2026 à Douala ». La date est celle du jour dans le fuseau de l'établissement ; la ville est le champ `city` de l'établissement. Tant que la ville n'est pas renseignée, la mention se limite à « Fait le 12 décembre 2026 » et l'envoi reste possible. La renseigner avec `PATCH /api/v1/establishments/{establishmentId}` et `{"city": "Douala"}` (permission `can_establishment_update`, 1 à 100 caractères).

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
| `502` | Aucun message n'a pu partir ; réessayer plus tard |

L'envoi est synchrone : désactiver le bouton pendant l'appel, car chaque nouvel appel renvoie un message.

## 6. Points d'attention CORS

Si le client web est sur une autre origine que l'API, le navigateur ne peut pas lire les en-têtes `Location` (section 2.1) et `Content-Disposition` (sections 4 et 5.1), car le backend ne les expose pas. Utiliser l'`id` du corps pour suivre l'import et choisir le nom des PDF côté client.
