# Rattacher un ou plusieurs élèves inscrits à une salle de classe

> État : **implémenté** le 13 décembre 2026. Contrat de référence : `doc-api.md`
> (« Rattacher des élèves inscrits à une salle ») et `swagger.yaml` ; contrat client :
> [contrat-api-rattachement-salle.md](contrat-api-rattachement-salle.md). Ce document garde la
> conception et ses raisons ; en cas d'écart, le contrat fait foi.

## Sommaire

0. [Contexte, périmètre et décisions](#0-contexte-périmètre-et-décisions)
1. [Le parcours](#1-le-parcours)
2. [Contrats API à concevoir](#2-contrats-api-à-concevoir)
3. [Constats du code](#3-constats-du-code)

Dans ce document, `{E}` désigne `/api/v1/establishments/{establishmentId}` et `{Y}` désigne
`{E}/school-years/{academicYearId}`.

---

## 0. Contexte, périmètre et décisions

### Périmètre

Ce lot **rattache à une salle des élèves déjà inscrits** dans une classe pour l'année. Il ne crée
**aucune** inscription, aucune créance et aucun paiement. L'inscription reste le parcours existant
`POST {Y}/enrollments`.

Deux situations sont visées :

- l'élève inscrit **sans salle** (`classroomId: null`), en général après un import CSV : l'import
  inscrit l'élève dans sa classe quand la salle est absente, non précisée ou pleine (V29) ;
- l'élève inscrit dans **une autre salle de la même classe**, à déplacer.

Aujourd'hui, ce geste se fait **un élève à la fois** avec `PATCH {Y}/enrollments/{enrollmentId}`
(`can_enrollment_update`). À la rentrée, une école doit placer des dizaines d'élèves. Elle doit aussi
voir combien de places restent dans chaque salle.

| Besoin | Contrat existant | Verdict |
|---|---|---|
| Rattacher plusieurs élèves à une salle | `PATCH {Y}/enrollments/{id}` traite un seul élève | insuffisant |
| Lister les élèves d'une classe à placer | `GET {Y}/classes/{schoolClassId}/students` liste les inscrits, sans dire qui est sans salle ni qui doit des frais bloquants | insuffisant |
| Connaître les places libres d'une salle | `ClassroomResponse` expose seulement `maxStudents` (vérifié) | absent |
| Déplacer un élève vers une autre **classe** | aucune route | hors périmètre (§ 2.4) |

### Décisions prises

1. **Cible** : une **salle** (`classroom`) de la classe où l'élève est déjà inscrit.
2. **Règle financière** : un élève peut être rattaché seulement si **aucun type de frais marqué
   « bloquant »** n'est impayé. On réutilise la configuration existante
   `GET {E}/tuition-fee-types/payment-order` (`priority`, `blocking`), sans créer de nouvelle option.
3. **Points d'entrée** : la fiche d'une classe et la liste des élèves.
4. **Capacité** : l'écran bloque l'envoi et affiche « 8 places libres sur 12 élèves sélectionnés ».
   Le serveur refuse quand même le lot entier si une place a été prise entre-temps.

---

## 1. Le parcours

Une seule fenêtre modale, ouverte depuis les deux points d'entrée, avec un parcours en deux étapes.

```
Point d'entrée A — fiche de la classe          Point d'entrée B — liste des élèves
« Sixième » > Élèves inscrits                   Cases à cocher sur les lignes
  [ Rattacher à une salle ]                     [ Rattacher 5 élèves à une salle ]
          │                                             │
          └──────────────► même fenêtre ◄───────────────┘
           (A : classe connue, candidats = inscrits de la classe ;
            B : élèves déjà choisis, classe à choisir)

Étape 1 — Salle et élèves
  ┌────────────────────────────────────────────────────────────┐
  │ Classe   [ Sixième ▾ ]   (B uniquement ; figée depuis A)   │
  │ Salle    [ Sixième A · 22/30 · 8 places libres ▾ ]         │
  │                                                            │
  │ Rechercher un élève  [ ada______________ ]                 │
  │ ☑ Lovelace Ada      STU-0001  Sans salle                   │
  │ ☑ Noether Emmy      STU-0002  Sixième B → Sixième A        │
  │ ☐ Turing Alan       STU-0005  Déjà dans Sixième A          │ ← case désactivée
  │ ☐ Curie Marie       STU-0003  🔒 Inscription : 50 000 XAF   │ ← frais bloquant, case désactivée
  │ ☐ Hopper Grace      STU-0004  Inscrite en Cinquième        │ ← B uniquement, case désactivée
  │ ☐ Liskov Barbara    STU-0006  Non inscrite cette année     │ ← B uniquement, case désactivée
  │                                                            │
  │ 8 places libres · 2 élèves sélectionnés                    │
  │                        [ Annuler ]  [ Continuer ]          │
  └────────────────────────────────────────────────────────────┘

Étape 2 — Confirmation
  « 2 élèves rattachés à Sixième A : 1 sans salle, 1 venant de Sixième B.
    Les inscriptions, présences et frais sont conservés. »
                           [ Revenir ]  [ Rattacher ]

Après l'envoi : la fenêtre se ferme, un message « 2 élèves rattachés à Sixième A » s'affiche,
et la liste d'origine est rafraîchie.
```

Les élèves non inscrits ou inscrits dans une autre classe n'apparaissent que depuis le point
d'entrée B, car ils y ont été cochés à l'avance. L'écran indique alors pourquoi ils ne peuvent pas
être rattachés et renvoie, pour un élève non inscrit, vers le parcours d'inscription.

**États à couvrir** : chargement, aucun candidat, erreur avec « Réessayer », refus du serveur détaillé
pour chaque élève, double soumission bloquée pendant l'envoi, focus rendu au bouton d'origine.

---

## 2. Contrats API à concevoir

### 2.1 Lire les candidats au rattachement (nouveau)

```
GET {Y}/classes/{schoolClassId}/classroom-assignment-candidates
    ?search=&withoutClassroomOnly=false&page=0&size=20
    &studentId=…&studentId=…
```

- **Permissions** : `can_enrollment_read`. Le champ `paymentEligibility` est renseigné seulement avec
  `can_tuition_read` ; sinon il vaut `null`.
- **Licences** : `STUDENT_RECORDS` et `SCHOOL_MANAGEMENT`. La partie financière exige aussi `TUITION` ;
  sans cette licence, `paymentEligibility` vaut `null`.
- **Deux modes de lecture** :
  - **sans `studentId`** (point d'entrée A) : les inscriptions **actives** de la classe pour l'année ;
  - **avec `studentId`**, répété de 1 à 100 fois (point d'entrée B) : exactement ces élèves, quelle
    que soit leur situation, pour expliquer pourquoi certains ne peuvent pas être rattachés. Un élève
    absent ou hors de l'établissement donne `404`.
- **`withoutClassroomOnly=true`** : seulement les élèves inscrits sans salle.
- Pas de filtre `onlyEligible` : l'éligibilité financière est calculée après la lecture paginée, et
  filtrer dessus casserait la pagination. Le client désactive les lignes inéligibles.
- **Pagination** : même enveloppe `PageResponse` que `GET {E}/students` (`content`, `page`, `first`,
  `last`, `totalElements`, `totalPages`). `size` va de 1 à 100 et vaut 20 par défaut. Tri par nom,
  prénom puis numéro.
- **`search`** : nom complet dans les deux ordres ou numéro, sans tenir compte de la casse, comme
  `GET {E}/students`.
- **Périmètre** : une classe d'un autre établissement renvoie `404`. Une classe sans salle active reste
  lisible : ses inscrits apparaissent, mais aucune salle ne peut les recevoir.

Un élément de `content` :

```json
{
  "studentId": "11111111-1111-4111-8111-111111111111",
  "studentNumber": "STU-00000001",
  "firstName": "Ada",
  "lastName": "Lovelace",
  "enrollmentId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "enrolledSchoolClassId": "…",
  "enrolledClassName": "Sixième",
  "currentClassroomId": null,
  "currentClassroomName": null,
  "eligible": true,
  "ineligibilityCode": null,
  "paymentEligibility": {
    "enabled": true, "mode": "FULL_PAYMENT", "priority": 2147483647,
    "blocked": false, "blockingFees": []
  }
}
```

`ineligibilityCode` :

| Code | Situation | Effet à l'écran |
|---|---|---|
| `null` | inscription active dans cette classe, sans salle ou dans une autre salle de la classe | case active |
| `BLOCKING_FEE_UNPAID` | un frais bloquant reste dû (§ 2.5) | case désactivée, frais affichés |
| `NOT_ENROLLED_IN_CLASS` | aucune inscription active cette année ; une inscription annulée compte comme absente | case désactivée, lien vers l'inscription |
| `ENROLLED_IN_OTHER_CLASS` | inscription active dans une autre classe | case désactivée (§ 2.4) |

La lecture porte sur la classe et ne connaît pas la salle choisie. Le front désactive donc aussi la
case quand `currentClassroomId` est égal à la salle choisie (« Déjà dans Sixième A »).

`paymentEligibility` reprend **exactement** le record existant `PaymentOrder.Eligibility`, déjà
exposé dans `StudentFeeChargeResponse` (vérifié). `blockingFees` contient des éléments
`PaymentOrder.BlockingFee` : `chargeId`, `feeId`, `feeTypeId`, `name`, `priority`, `remainingDue`,
`remainingTotal`, `currency`. `priority` vaut la valeur sentinelle `2147483647`, qui signifie « tous
les types bloquants » (§ 3.2).

### 2.2 Rattacher le lot (nouveau)

```
PUT {Y}/classes/{schoolClassId}/classrooms/{classroomId}/students
```

Pas d'en-tête `Idempotency-Key` : le seul magasin d'idempotence existant est financier
(`tuition_financial_operations`, lié à un élève), et le `PUT` est idempotent par nature.

```json
{ "studentIds": ["11111111-1111-4111-8111-111111111111", "22222222-2222-4222-8222-222222222222"] }
```

- **Permission** : `can_enrollment_update`, la même que `PATCH {Y}/enrollments/{id}`. Aucune
  inscription n'est créée, donc `can_enrollment_create` n'est pas demandé.
- **Licences** : `STUDENT_RECORDS` et `SCHOOL_MANAGEMENT` (contrôlée par le catalogue des classes). La règle des frais
  bloquants s'applique seulement si l'établissement a la licence `TUITION` et l'ordre de paiement activé.
- **Effet** : pour chaque élève, l'inscription active change de salle. L'inscription, ses présences et
  ses frais sont conservés, comme pour le `PATCH` existant. Rien n'est facturé.
- **Atomicité** : tout ou rien, comme `POST {E}/classes/bulk` et l'import CSV. Si une entrée est
  refusée, aucun changement de salle n'est conservé.
- **`studentIds`** : de 1 à 100 UUID, distincts et non nuls.
- **Ajout uniquement** : le lot n'enlève personne de la salle. `PUT` désigne ici « ces élèves sont dans
  cette salle » ; répéter la requête produit le même état.

Réponse `200 OK` :

```json
{
  "schoolClassId": "…", "classroomId": "…",
  "assignedCount": 2, "unchangedCount": 1,
  "occupiedSeats": 24, "remainingSeats": 6,
  "assignments": [
    { "studentId": "1111…", "enrollmentId": "aaaa…", "previousClassroomId": null, "status": "ASSIGNED" },
    { "studentId": "2222…", "enrollmentId": "bbbb…", "previousClassroomId": "cccc…", "status": "ASSIGNED" },
    { "studentId": "3333…", "enrollmentId": "dddd…", "previousClassroomId": "…", "status": "UNCHANGED" }
  ]
}
```

Un élève déjà dans la salle visée n'est pas une erreur : il revient en `UNCHANGED`, ne consomme
aucune place et n'est pas vérifié contre les frais bloquants.

#### Erreurs

Les conflits métier sont renvoyés en `application/problem+json` avec une propriété `code`, comme
`ENROLLMENT_PAYMENT_REQUIRED` et `PAYMENT_ORDER_BLOCKED` aujourd'hui (vérifié).

| Statut | `code` | Cause | Données renvoyées |
|---|---|---|---|
| `400` | — | lot vide, plus de 100 entrées, doublons ou UUID invalide | — |
| `401` | — | JWT absent, invalide ou expiré | — |
| `403` | — | permission, périmètre ou licence manquante | — |
| `404` | — | classe, salle ou élève absent ou hors périmètre ; salle d'une autre classe, d'une autre année ou désactivée | — |
| `409` | `NOT_ENROLLED_IN_CLASS` | au moins un élève n'a pas d'inscription active cette année | `studentIds` |
| `409` | `ENROLLED_IN_OTHER_CLASS` | au moins un élève est inscrit dans une autre classe | `studentIds` |
| `409` | `ASSIGNMENT_BLOCKING_FEE_UNPAID` | au moins un élève doit un frais bloquant | `students: [{studentId, blockingFees}]` ; `blockingFees` seulement avec `can_tuition_read` |
| `409` | `CLASSROOM_CAPACITY_EXCEEDED` | pas assez de places libres pour les élèves qui entrent | `remainingSeats`, `requestedCount` |

Si plusieurs refus s'appliquent, le serveur renvoie le premier dans l'ordre du tableau.

Le serveur évalue toujours la règle des frais bloquants, même sans `can_tuition_read`. Il n'expose
le détail des frais qu'à un utilisateur qui a ce droit.

#### Concurrence

`resolveEnrollmentClassroom` verrouille la classe (`SELECT … FOR UPDATE`) pour toute inscription et
tout changement de salle (vérifié). Le lot passe par cette même méthode : il est donc traité un par un
avec ces opérations pour une même classe. Il verrouille ensuite les inscriptions visées dans l'ordre de
leurs identifiants, puis compte les places sous ce verrou.

### 2.3 Ajouter des champs à un contrat existant : `ClassroomResponse`

Ajouter `occupiedSeats` et `remainingSeats` (entiers, `remainingSeats = max(0, maxStudents − occupiedSeats)`)
à `GET {Y}/classes/{schoolClassId}/classrooms` et aux autres réponses qui renvoient une salle.

Aujourd'hui, le front compte lui-même l'occupation des salles, à partir de la liste des inscriptions
de l'année. Ce comptage est faux dès que la liste est partielle, et il oblige à charger toutes les
inscriptions. `occupiedSeats` reprend le comptage que fait déjà le serveur quand il refuse une salle
pleine (inscriptions `ACTIVE` de la salle). Il doit être calculé par une agrégation unique, et non
par une requête pour chaque salle.

Il serait utile d'ajouter aussi à `SchoolClassResponse` un `unassignedStudentCount` : le nombre
d'inscrits actifs sans salle. Il permet d'afficher sur la fiche de la classe « 12 élèves sans salle »
et d'y mettre le bouton de rattachement.

### 2.4 Hors périmètre : le changement de classe

Un élève inscrit dans une autre classe ne peut pas être rattaché. Changer de classe modifie les frais
propres à la classe, déjà mis à sa charge, et aucune route ne gère ce cas. Ce lot le refuse
explicitement (`ENROLLED_IN_OTHER_CLASS`). Un vrai transfert demande un contrat séparé, qui doit
trancher le sort des créances de l'ancienne classe, la création de celles de la nouvelle, le
traitement des paiements déjà encaissés et la traçabilité du mouvement.

### 2.5 Règle des frais bloquants

Tous les élèves visés sont déjà inscrits : leurs créances de classe existent. La règle s'applique donc
sur ces créances, sans cas particulier :

- l'élève est bloqué si au moins une créance active d'un type marqué bloquant reste due ;
- en mode `FULL_PAYMENT`, tout le restant dû compte ; en mode `DUE_INSTALLMENTS`, seules les
  échéances exigibles comptent ;
- l'ordre de paiement est désactivé par défaut (`enabled: false`). Dans ce cas, aucun élève n'est
  bloqué pour raison financière.

**À confirmer** : un élève importé sans salle a toutes ses créances dues, car l'import ne demande
aucun paiement. Si l'inscription est marquée bloquante, il ne pourra être rattaché qu'après passage
à la caisse. C'est l'effet voulu de la décision 2, mais il touchera la majorité des élèves importés.

### 2.6 Enregistrement front des permissions

Les deux routes doivent être ajoutées au fichier front `api-permissions.ts` :

```ts
["GET", ".../classes/{schoolClassId}/classroom-assignment-candidates", "can_enrollment_read"],
["PUT", ".../classes/{schoolClassId}/classrooms/{classroomId}/students", "can_enrollment_update"],
```

---

## 3. Constats du code

### 3.1 Seule une inscription active peut changer de salle

`EnrollmentApplicationService.changeClassroom` refuse une inscription qui n'est pas active (vérifié).
Un élève dont l'inscription a été annulée est donc traité comme non inscrit
(`NOT_ENROLLED_IN_CLASS`). Il ne peut pas non plus être réinscrit la même année : la création refuse
tout élève qui a déjà une inscription pour l'année, quel que soit son statut.

### 3.2 La règle bloquante dépend d'une priorité cible

`PaymentOrder.evaluate(config, priority, debts, today)` retient seulement les types bloquants de
priorité **strictement inférieure** à la priorité visée. Cette priorité vient du type de frais que l'on
encaisse. Le rattachement n'encaisse rien. Il doit donc évaluer avec une priorité sentinelle
(`Integer.MAX_VALUE`) pour retenir tous les types bloquants.

### 3.3 Réutiliser le changement de salle existant

Le lot doit réutiliser les règles de `changeClassroom` : salle active de la même classe et de la même
année (`resolveEnrollmentClassroom`), inscription active, capacité. Il ajoute trois éléments : la
transaction unique pour tout le lot, le verrouillage ordonné des inscriptions (§ 2.2) et la règle des
frais bloquants.

### 3.4 Où se trouve le code

- `enrollments/api/controller/ClassroomAssignmentController` : les deux routes.
- `enrollments/application/ClassroomAssignmentApplicationService` : lecture des candidats et lot atomique.
- `enrollments/infrastructure/persistence/JdbcClassroomAssignmentCandidateRepository` : lecture paginée
  bornée à l'établissement et à l'année.
- `tuition/infrastructure/persistence/PaymentOrderClassroomAssignmentGateway` et
  `PaymentOrderService.classroomAssignmentEligibilities` : règle des frais bloquants.
- `schoolclasses` : `occupiedSeats` / `remainingSeats` (`ClassroomResponse`) et `unassignedStudentCount`
  (`SchoolClassResponse`).
- Tests : `ClassroomAssignmentControllerTests`.
