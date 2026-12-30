# Contrat API — encaissements, modèles de paiement, dérogations et certificat de scolarité

Ce contrat s'adresse à l'équipe qui développe l'interface web. Le détail exhaustif des schémas est dans `swagger.yaml`.

## Sommaire

1. [Parcours d'encaissement](#1-parcours-dencaissement)
2. [Modèles de paiement](#2-modèles-de-paiement)
3. [Rechercher un élève](#3-rechercher-un-élève)
4. [Formulaire d'encaissement](#4-formulaire-dencaissement)
5. [Encaisser](#5-encaisser)
6. [Dérogations](#6-dérogations)
7. [Certificat de scolarité](#7-certificat-de-scolarité)

## Règles communes

- `{E}` désigne `/api/v1/establishments/{establishmentId}` et `{Y}` désigne `{E}/school-years/{academicYearId}`.
- En-tête obligatoire : `Authorization: Bearer <accessToken>`.
- Identifiants en UUID, dates au format `AAAA-MM-JJ`, montants avec deux décimales au plus, devise sur trois lettres.
- Les erreurs métier ont la forme `{ "status", "title", "detail", "code" }`. Tester `code`, jamais le texte de `detail`.

| Statut | Signification commune |
|---|---|
| `400` | Corps, paramètre ou date invalide |
| `401` | Jeton absent, invalide ou expiré |
| `403` | Permission, périmètre ou licence `TUITION` manquants |
| `404` | Ressource absente, désactivée ou d'un autre établissement |
| `409` | Règle de paiement, solde ou doublon |

**`Idempotency-Key`** (1 à 100 caractères) est obligatoire là où c'est indiqué. Générer une clé par opération et la **conserver** si le réseau échoue : le même corps avec la même clé renvoie le premier résultat, sans second encaissement. La même clé avec un corps différent renvoie `409`.

## 1. Parcours d'encaissement

1. L'utilisateur choisit un type de frais : `GET {Y}/fee-collections/form?feeTypeId=…`.
2. Réponse `nextStep: "IDENTIFY_STUDENT"`. Si `studentCreationAllowed` vaut `true` (préinscription et inscription), demander si l'élève a déjà un dossier.
   - Oui, ou `studentCreationAllowed: false` : le retrouver par autocomplétion (section 3).
   - Non : le créer avec `POST {E}/students` (permission `can_student_create`).
3. Rappeler le formulaire avec `studentId`.
   - `ENROLL_STUDENT` : l'élève n'est pas inscrit cette année. Ouvrir le parcours `POST {Y}/enrollments`, qui rend ses frais dus sans les encaisser, puis recharger ce formulaire.
   - `COLLECT` : afficher les frais de `options`, puis encaisser (section 5).

Avant l'inscription, `POST {Y}/fee-collections/charges` rend dus les frais configurés de l'élève : ces créances ouvertes s'encaissent aussitôt. Sans créance ouverte, seule la préinscription s'encaisse avant l'inscription.

## 2. Modèles de paiement

### 2.1 Lister

`GET {E}/payment-plans` — permission `can_payment_plan_read`. Renvoie toutes les versions ; n'afficher que `enabled: true`.

### 2.2 Créer ou modifier

`POST {E}/payment-plans` — permission `can_payment_plan_create`, réponse `201`.

```json
{
  "feeTypeId": "44444444-4444-4444-8444-444444444444",
  "academicYearId": "22222222-2222-4222-8222-222222222222",
  "schoolClassIds": ["77777777-7777-4777-8777-777777777777"],
  "studentIds": [],
  "enrollmentType": null,
  "name": "Scolarité en deux tranches",
  "defaultPlan": true,
  "replacesPlanId": null,
  "terms": {
    "mode": "INSTALLMENTS",
    "chargeMode": "ANNUAL",
    "installments": [
      { "label": "Tranche 1", "value": { "percentage": 60 }, "due": { "anchor": "ENROLLMENT", "offsetDays": 0 }, "requiredAtEnrollment": true, "graceDays": 5 },
      { "label": "Tranche 2", "value": { "percentage": 40 }, "due": { "anchor": "ENROLLMENT", "offsetDays": 60 }, "requiredAtEnrollment": false, "graceDays": 5 }
    ],
    "partialPaymentPolicy": "DEROGATION_REQUIRED",
    "discountOffer": { "label": "Remise fratrie", "value": { "percentage": 10 }, "validUntil": "2026-12-31", "derogationRequired": false }
  }
}
```

| Champ | Règle |
|---|---|
| `feeTypeId` | Obligatoire, type actif |
| `feeId` | Facultatif : modèle réservé à un seul frais ; exige `academicYearId` |
| `academicYearId` | Facultatif ; `null` = toutes les années |
| `schoolClassIds` | 200 classes au plus |
| `studentIds` | 500 élèves au plus |
| `enrollmentType` | `NEW`, `RENEWAL` ou `null` (les deux) |
| `defaultPlan` | `true` : appliqué sans demander de choix |
| `replacesPlanId` | Modifier un modèle = créer une version qui remplace celle-ci |

Classes et élèves s'additionnent : le modèle vaut pour un élève d'une des classes **ou** nommé. Deux listes vides signifient tous les élèves. L'ancien champ `schoolClassId` reste accepté, sans `schoolClassIds`.

Si plusieurs modèles conviennent, le plus précis l'emporte, dans cet ordre : élève nommé, frais, année, classe, type d'inscription.

Dans une modification, `feeTypeId`, `feeId`, `academicYearId` et `enrollmentType` doivent rester identiques. Les échéanciers déjà créés gardent leurs règles.

**Champs de `terms`**

| Champ | Valeurs |
|---|---|
| `mode` | `FULL` (une fois), `INSTALLMENTS` (tranches), `DEFERRED`, `PERIODIC` |
| `installments[].value` | `percentage` (4 décimales au plus) **ou** `amount`. La somme doit couvrir exactement le frais : avec 3 tranches, utiliser 33,3333 / 33,3333 / 33,3334 |
| `installments[].due` | `{ "anchor": "FIXED", "date": … }`, ou `ENROLLMENT` / `SCHOOL_START` avec `offsetDays` |
| `installments[].graceDays` | Délai de grâce de 0 à 365 jours |
| `partialPaymentPolicy` | `ALLOWED` (défaut), `DEROGATION_REQUIRED`, `REFUSED` |
| `discountOffer` | `null`, ou `label` (120 caractères), `value`, `validUntil` facultatif, `derogationRequired` |

Erreurs : `400` règles incohérentes ; `404` classe ou élève d'un autre établissement ; `409` modèle par défaut déjà présent pour la même portée, ou version déjà remplacée.

### 2.3 Désactiver

`DELETE {E}/payment-plans/{planId}` — permission `can_payment_plan_delete`, réponse `204`. Les échéanciers existants ne changent pas.

### 2.4 Frais de type « Autres »

`POST {Y}/tuition-fees` exige `description` (500 caractères au plus) lorsque le type a le code `AUTRES`. Sinon : `400`, `code: "FEE_DESCRIPTION_REQUIRED"`. Les réponses de frais contiennent `description`, éventuellement `null`.

`paymentTerms` crée un règlement **propre au frais**, prioritaire sur le modèle du type. Ne pas l'envoyer pour suivre le modèle.

## 3. Rechercher un élève

`GET {E}/students?search=diallo aw&page=0&size=10` — permission `can_student_read`.

`search` porte sur le nom complet, dans les deux ordres, ou sur le numéro, sans tenir compte de la casse. Au-delà de 100 caractères : `400`. La réponse est la page habituelle (`content`, `page`, `first`, `last`, `totalElements`, `totalPages`), limitée aux élèves actifs.

Attendre environ 250 ms après la frappe et ignorer les réponses dépassées.

## 4. Formulaire d'encaissement

`GET {Y}/fee-collections/form` — permissions `can_payment_record` **et** `can_tuition_read`.

| Paramètre | Rôle |
|---|---|
| `feeTypeId` | Obligatoire |
| `studentId` | Élève choisi |
| `schoolClassId` | Classe envisagée, pour une préinscription ; ignoré si l'élève est inscrit |
| `paymentPlanId` | Modèle choisi lorsque `selectionRequired` vaut `true` |

```json
{
  "feeTypeId": "44444444-4444-4444-8444-444444444444",
  "feeTypeCode": "SCOLARITE",
  "feeTypeName": "Scolarité",
  "nextStep": "COLLECT",
  "studentCreationAllowed": false,
  "descriptionRequired": false,
  "customFeeAllowed": false,
  "studentId": "66666666-6666-4666-8666-666666666666",
  "enrollmentId": "88888888-8888-4888-8888-888888888888",
  "schoolClassId": "77777777-7777-4777-8777-777777777777",
  "options": [{
    "feeId": "55555555-5555-4555-8555-555555555555",
    "chargeId": null,
    "name": "Scolarité 2026",
    "description": null,
    "currency": "XAF",
    "allowedPlans": [{ "id": "99999999-9999-4999-8999-999999999999", "name": "Scolarité en deux tranches", "defaultPlan": true }],
    "selectedPlanId": "99999999-9999-4999-8999-999999999999",
    "selectionRequired": false,
    "gross": 300000.00, "discount": 0.00, "net": 300000.00, "paid": 0.00, "balance": 300000.00,
    "expectedAmount": 180000.00,
    "partialPaymentPolicy": "DEROGATION_REQUIRED",
    "discountProposal": { "label": "Remise fratrie", "amount": 30000.00, "validUntil": "2026-12-31", "derogationRequired": false },
    "installments": [
      { "order": 0, "label": "Tranche 1", "amount": 180000.00, "dueOn": "2026-12-12", "graceEndsOn": "2026-12-17" },
      { "order": 1, "label": "Tranche 2", "amount": 120000.00, "dueOn": "2027-02-10", "graceEndsOn": "2027-02-15" }
    ],
    "paymentEligibility": null
  }]
}
```

| Champ | Utilisation |
|---|---|
| `customFeeAllowed` | Type « Autres » et élève inscrit : proposer un nouveau paiement décrit (`otherFee`) |
| `chargeId` | `null` : la créance sera créée au premier versement |
| `selectionRequired` | `true` : plusieurs modèles, sans défaut qui l’emporte (aucun, ou plusieurs aussi précis). Les montants sont `null` ; faire choisir un modèle et rappeler le formulaire |
| `expectedAmount` | Montant attendu maintenant : reste de la prochaine tranche non soldée |
| `allowedPlans` | Modèles sélectionnables, y compris pour une créance ouverte sans versement. Après un changement de choix, rappeler le formulaire avec `paymentPlanId` |
| `installments` | Tranches restant à payer. Elles se règlent dans l'ordre des échéances : `amount` est le cumul des tranches choisies. Pour en régler une avant une précédente non soldée, envoyer leurs `order` dans `installmentOrders`, avec un motif |
| `discountProposal` | Remise applicable une seule fois ; `null` si aucune ou si elle a expiré |
| `paymentEligibility` | Si `blocked: true`, d'autres frais doivent être réglés avant |

## 5. Encaisser

`POST {Y}/fee-collections` — réponse `201`, en-tête `Idempotency-Key` obligatoire.

| Permission | Quand |
|---|---|
| `can_payment_record` | Toujours |
| `can_tuition_create` | Avec `otherFee` |
| `can_payment_schedule_override` | Avec `derogationReason` |

Frais existant :

```json
{
  "studentId": "66666666-6666-4666-8666-666666666666",
  "feeTypeId": "44444444-4444-4444-8444-444444444444",
  "feeId": "55555555-5555-4555-8555-555555555555",
  "paymentPlanId": "99999999-9999-4999-8999-999999999999",
  "amount": 180000,
  "paymentMethodCode": "CASH",
  "reference": "CAISSE-42",
  "applyProposedDiscount": true
}
```

Achat divers (type « Autres ») :

```json
{
  "studentId": "66666666-6666-4666-8666-666666666666",
  "feeTypeId": "33333333-3333-4333-8333-333333333333",
  "otherFee": { "description": "Achat de tenue", "amount": 15000, "currency": "XAF" },
  "amount": 15000,
  "paymentMethodCode": "CASH"
}
```

- Envoyer `feeId` **ou** `otherFee`, jamais les deux.
- `paymentPlanId` : envoyer `selectedPlanId` s'il est renseigné. Un autre modèle est accepté tant que la créance n'a reçu aucun versement ; ensuite, `409`.
- `otherFee.dueDate` est facultatif : date du jour par défaut.
- `description` précise le **moyen** de paiement et devient obligatoire pour `OTHER`. L'objet de l'achat va dans `otherFee.description`.
- La remise réduit les dernières tranches. Le montant versé ne peut pas dépasser le solde après remise.

Réponse :

```json
{
  "feeId": "55555555-5555-4555-8555-555555555555",
  "chargeId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "discount": 30000.00,
  "net": 270000.00,
  "totalPaid": 180000.00,
  "balance": 90000.00,
  "payment": { "id": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "receiptNumber": "REC-00000001", "amount": 180000.00, "currency": "XAF" }
}
```

`payment` est abrégé ici. Son `id` permet de télécharger le reçu : `GET {Y}/payments/{paymentId}/receipt/pdf`.

| Erreur | Réaction attendue |
|---|---|
| `400 FEE_DESCRIPTION_REQUIRED` | Demander l'objet du paiement « Autres » |
| `400 PAYMENT_DESCRIPTION_REQUIRED` | Demander la description du moyen `OTHER` |
| `409 PARTIAL_PAYMENT_REFUSED` | Encaisser au moins `expectedAmount` |
| `409 PAYMENT_DEROGATION_REQUIRED` | Demander un motif ou encaisser `expectedAmount` |
| `409 INSTALLMENT_ORDER_DEROGATION_REQUIRED` | Demander un motif ou régler d'abord la tranche précédente |
| `409 DISCOUNT_DEROGATION_REQUIRED` | Demander un motif ; `discountAmount` est fourni |
| `409 ENROLLMENT_REQUIRED` | Ouvrir le parcours d'inscription |
| `409 PAYMENT_ORDER_BLOCKED` | Afficher `blockingFees` |
| `409` sans `code` | Solde dépassé ou clé réutilisée : recharger le formulaire |

```json
{ "status": 409, "code": "PAYMENT_DEROGATION_REQUIRED", "expectedAmount": 180000.00, "currency": "XAF", "detail": "…" }
```

En cas d'erreur, rien n'est enregistré : ni créance, ni frais « Autres », ni remise.

## 6. Dérogations

Une dérogation est accordée immédiatement par une personne qui détient `can_payment_schedule_override`. Elle exige un motif (1 000 caractères au plus), conservé avec l'auteur et la date. Sans cette permission, la caisse envoie une demande (`payment-changes`, voir `doc-api.md`), appliquée après l'accord de l'administrateur ou de son délégué.

### 6.1 À l'encaissement

Champ `derogationReason`, accepté par :

- `POST {Y}/fee-collections` ;
- `POST {Y}/students/{studentId}/tuition-fees/{chargeId}/payments` ;
- `POST {Y}/students/{studentId}/payment-batches`.

Il autorise un versement inférieur au montant attendu si le modèle vaut `DEROGATION_REQUIRED`, ou la remise si elle porte `derogationRequired: true`. Sur `fee-collections`, il autorise aussi à régler les tranches de `installmentOrders` avant une tranche précédente non soldée. Il ne lève **jamais** un refus `REFUSED`.

### 6.2 À l'inscription

Dans `POST {Y}/enrollments`, par frais :

```json
"financialSelections": [{
  "feeId": "55555555-5555-4555-8555-555555555555",
  "approveDeferral": false,
  "overrideMinimum": true,
  "discountAmount": 25000,
  "reason": "Accord de la direction"
}]
```

| Champ | Effet |
|---|---|
| `approveDeferral` | Approuve un report soumis à accord |
| `overrideMinimum` | Inscrit sans le minimum exigé |
| `discountAmount` | Accorde une remise libre |
| `applyProposedDiscount` | Applique la remise du modèle ; sans motif, sauf si elle exige une dérogation : utiliser alors `discountAmount` et `reason` |

`approveDeferral`, `overrideMinimum` et `discountAmount` exigent la permission de dérogation et `reason`.

### 6.3 Sur un échéancier existant

`POST {Y}/students/{studentId}/payment-schedules/{chargeId}/adjustments` — réponse `200` avec l'échéancier à jour, `Idempotency-Key` obligatoire.

Permission `can_payment_schedule_update` ; `DISCOUNT`, `WAIVE` et `CANCEL` exigent en plus `can_payment_schedule_override`.

```json
{ "kind": "DEFER", "reason": "Salaire versé le 5", "installmentId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc", "dueOn": "2027-01-05", "graceDays": 5 }
```

| `kind` | Champs propres | Effet |
|---|---|---|
| `DEFER` | `installmentId`, `dueOn`, `graceDays` | Reporte une tranche |
| `RESCHEDULE` | `installments: [{ label, amount, dueOn, graceDays }]` | Redécoupe exactement le reste dû |
| `DISCOUNT` | `discountAmount` | Fixe la remise cumulée |
| `WAIVE` | — | Exonère le reste dû |
| `CANCEL` | — | Annule le reste dû |

`409` : somme différente du reste dû, remise trop élevée ou échéancier clos.

### 6.4 Historique

`GET {Y}/students/{studentId}/payment-schedules/{chargeId}/events` — permission `can_payment_schedule_read`.

Réponse `{ "events": [{ "id", "chargeId", "kind", "reason", "beforeJson", "afterJson", "createdBy", "createdAt" }] }`. Un versement partiel dérogatoire porte `kind: "PARTIAL_PAYMENT_DEROGATION"`.

## 7. Certificat de scolarité

### 7.1 Télécharger le PDF

`GET {Y}/students/{studentId}/enrollment-certificate/pdf`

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

Utiliser `responseType: 'blob'`.

### 7.2 Envoyer par e-mail au tuteur

`POST {Y}/students/{studentId}/enrollment-certificate/email`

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
