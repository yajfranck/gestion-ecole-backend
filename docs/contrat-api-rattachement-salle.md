# Contrat API : rattacher des élèves inscrits à une salle

## Sommaire

1. [Lire les candidats](#1-lire-les-candidats)
2. [Rattacher un lot](#2-rattacher-un-lot)
3. [Places des salles et élèves sans salle](#3-places-des-salles-et-élèves-sans-salle)
4. [Permissions côté client](#4-permissions-côté-client)
5. [Recettes d'intégration](#5-recettes-dintégration)

## Règles communes

- Dans ce document, `{Y}` désigne `/api/v1/establishments/{establishmentId}/school-years/{academicYearId}`.
- En-tête obligatoire : `Authorization: Bearer <accessToken>`.
- Les identifiants sont des UUID.
- Ce parcours **ne crée aucune inscription** et n'encaisse rien. Il change seulement la salle
  d'élèves déjà inscrits dans la classe. Pour inscrire un élève, utiliser le parcours d'inscription.
- Les erreurs métier ont la forme `{ "status", "title", "detail", "code", ... }`.

| Code | Signification commune |
|---|---|
| `401` | Jeton absent, invalide ou expiré |
| `403` | Permission, périmètre ou licence manquants |
| `404` | Ressource absente, archivée ou appartenant à un autre établissement |

## 1. Lire les candidats

`GET {Y}/classes/{schoolClassId}/classroom-assignment-candidates`

Permission : `can_enrollment_read`. Ajouter `can_tuition_read` pour recevoir le détail des frais.

| Paramètre | Défaut | Rôle |
|---|---|---|
| `search` | — | Nom (deux ordres) ou numéro, insensible à la casse, 100 caractères au plus |
| `withoutClassroomOnly` | `false` | `true` : seulement les inscrits sans salle |
| `studentId` | — | Répété de 1 à 100 fois ; voir les deux modes ci-dessous |
| `page` | `0` | ≥ 0 |
| `size` | `20` | de 1 à 100 |

**Deux modes :**

- **Depuis la fiche d'une classe**, sans `studentId` : les élèves inscrits dans cette classe.
- **Depuis la liste des élèves**, avec les élèves cochés :
  `?studentId=<uuid>&studentId=<uuid>`. Le serveur renvoie exactement ces élèves, y compris ceux
  qui ne peuvent pas être rattachés, avec la raison. `search` et `withoutClassroomOnly` sont ignorés.

Réponse `200` :

```json
{
  "content": [
    {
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
      "paymentEligibility": {
        "enabled": true, "mode": "FULL_PAYMENT", "priority": 2147483647,
        "blocked": false, "blockingFees": []
      }
    }
  ],
  "page": 0, "first": true, "last": true, "totalElements": 1, "totalPages": 1
}
```

| `ineligibilityCode` | Libellé suggéré | Case |
|---|---|---|
| `null` | « Sans salle » ou « Sixième B → Sixième A » | active |
| `BLOCKING_FEE_UNPAID` | « 🔒 » + frais dus (`paymentEligibility.blockingFees`) | désactivée |
| `NOT_ENROLLED_IN_CLASS` | « Non inscrit cette année » + lien vers l'inscription | désactivée |
| `ENROLLED_IN_OTHER_CLASS` | « Inscrit en {enrolledClassName} » | désactivée |

À gérer côté écran :

- **Déjà dans la salle choisie** : la lecture ne connaît pas la salle choisie. Désactiver la case quand
  `currentClassroomId === salleChoisie.id` (« Déjà dans Sixième A »).
- **`paymentEligibility`** vaut `null` sans `can_tuition_read`, sans la licence `TUITION`, ou pour un
  élève qui n'est pas inscrit dans la classe. Sa forme est celle déjà affichée par le composant
  d'ordre de paiement : aucun nouveau modèle n'est nécessaire. `eligible` reste fiable dans tous les cas.
- `priority: 2147483647` signifie « tous les types bloquants ». Ne pas l'afficher.

Erreurs : `400` (paramètre invalide), `401`, `403`, `404` (année, classe ou élève demandé introuvable).

## 2. Rattacher un lot

`PUT {Y}/classes/{schoolClassId}/classrooms/{classroomId}/students`

Permission : `can_enrollment_update`. Aucun en-tête `Idempotency-Key`.

```json
{ "studentIds": ["11111111-1111-4111-8111-111111111111", "22222222-2222-4222-8222-222222222222"] }
```

| Champ | Obligatoire | Règles |
|---|---|---|
| `studentIds` | oui | 1 à 100 UUID, non nuls, sans doublon |

Réponse `200` :

```json
{
  "schoolClassId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
  "classroomId": "dddddddd-dddd-4ddd-8ddd-dddddddddddd",
  "assignedCount": 2,
  "unchangedCount": 1,
  "occupiedSeats": 24,
  "remainingSeats": 6,
  "assignments": [
    { "studentId": "1111…", "enrollmentId": "aaaa…", "previousClassroomId": null, "status": "ASSIGNED" },
    { "studentId": "2222…", "enrollmentId": "bbbb…", "previousClassroomId": "eeee…", "status": "ASSIGNED" },
    { "studentId": "3333…", "enrollmentId": "ffff…", "previousClassroomId": "dddd…", "status": "UNCHANGED" }
  ]
}
```

- **Tout ou rien** : si un élève est refusé, aucun élève du lot ne change de salle.
- `UNCHANGED` : élève déjà dans la salle. Ce n'est pas une erreur, et il ne prend pas de place.
- Renvoyer la même requête après une coupure réseau est sans danger : les élèves déjà placés
  reviennent en `UNCHANGED`.
- `occupiedSeats` et `remainingSeats` décrivent la salle **après** l'opération : les utiliser pour le
  message de succès sans relire les salles.

### Erreurs `409`

Un seul refus est renvoyé, le premier dans cet ordre :

| `code` | Propriétés | Message suggéré |
|---|---|---|
| `NOT_ENROLLED_IN_CLASS` | `studentIds` | « Ces élèves ne sont pas inscrits cette année : … » |
| `ENROLLED_IN_OTHER_CLASS` | `studentIds` | « Ces élèves sont inscrits dans une autre classe : … » |
| `ASSIGNMENT_BLOCKING_FEE_UNPAID` | `students: [{ studentId, blockingFees }]` | « Frais bloquants impayés pour : … » |
| `CLASSROOM_CAPACITY_EXCEEDED` | `remainingSeats`, `requestedCount` | « 8 places libres pour 12 élèves » |

`blockingFees` vaut `null` sans `can_tuition_read` : afficher alors seulement les noms des élèves.

```json
{
  "type": "about:blank", "title": "Conflict", "status": 409,
  "detail": "The classroom does not have enough free seats",
  "code": "CLASSROOM_CAPACITY_EXCEEDED", "remainingSeats": 1, "requestedCount": 2
}
```

Autres erreurs : `400` (liste vide, plus de 100 éléments, doublon, UUID invalide), `401`, `403`, `404`
(salle d'une autre classe ou désactivée, élève introuvable).

## 3. Places des salles et élèves sans salle

Deux contrats existants reçoivent de nouveaux champs. Ces ajouts ne cassent rien pour un client actuel.

**Salles** — `GET {Y}/classes/{schoolClassId}/classrooms` (et la consultation, la création et la
modification d'une salle) :

```json
{ "id": "…", "name": "Sixième A", "maxStudents": 30, "occupiedSeats": 22, "remainingSeats": 8, "…": "…" }
```

Le serveur calcule ces nombres avec la même règle que son contrôle de capacité. **Supprimer les
comptages locaux** faits à partir de la liste des inscriptions (formulaire d'inscription, changement
de salle). Libellé commun : « Sixième A · 22/30 · 8 places libres ». Ces deux champs ne valent `null`
que dans la prévisualisation de reprise d'année.

**Classes** — `GET /api/v1/establishments/{establishmentId}/classes?academicYearId=…` :
`unassignedStudentCount` donne le nombre d'inscrits sans salle. Il permet d'afficher
« 12 élèves sans salle » et le bouton « Rattacher à une salle » sur la fiche de la classe.

## 4. Permissions côté client

Entrées à ajouter à `api-permissions.ts` :

```ts
["GET", ".../classes/{schoolClassId}/classroom-assignment-candidates", "can_enrollment_read"],
["PUT", ".../classes/{schoolClassId}/classrooms/{classroomId}/students", "can_enrollment_update"],
```

Masquer le bouton et les cases à cocher sans `can_enrollment_update`. Le serveur contrôle de toute façon.

## 5. Recettes d'intégration

1. **Fiche de classe** : charger les salles (avec `remainingSeats`), puis
   `classroom-assignment-candidates?withoutClassroomOnly=true`.
2. **Liste des élèves** : à l'ouverture, appeler `classroom-assignment-candidates?studentId=…` avec
   les élèves cochés, une fois la classe choisie.
3. **Bloquer l'envoi** quand le nombre d'élèves sélectionnés qui entrent dans la salle dépasse
   `remainingSeats`. Le serveur refuse quand même (`CLASSROOM_CAPACITY_EXCEEDED`) si une place a été
   prise entre-temps.
4. **Revalider la sélection avant l'envoi** : retirer les élèves inéligibles et ceux déjà dans la salle.
5. **Après un `409`** : afficher le refus élève par élève, recharger les candidats et garder la sélection.
6. **Au changement d'établissement ou d'année** : vider candidats et sélection, et ignorer les
   réponses encore en cours.
