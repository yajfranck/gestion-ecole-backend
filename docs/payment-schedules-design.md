# Échéances et modalités de paiement — conception

## Analyse de l’existant

Le monolithe Spring Boot Java 21 sépare les contrôleurs/records, services applicatifs, domaine et persistance. `tuition` contient déjà `TuitionFeeType` (catalogue établissement, dont six types protégés), `TuitionFee` (grille annuelle/classe/élève), `StudentFeeCharge` (créance individuelle et copie tarifaire), `TuitionPayment` (paiement immuable et reçu) et les modes de paiement. `enrollments` utilise `EnrollmentFeeChargeGateway` pour créer les créances et encaisser dans la même transaction que l’inscription. `TuitionPaymentRecorder` verrouille la créance contre les doubles règlements. Les licences et permissions sont contrôlées côté serveur. Les migrations sont Flyway/PostgreSQL avec tests H2.

Présents : portées annuelles et multiclasse, paiements partiels, reçus, inscription transactionnelle, acceptation explicite d’une avance, isolation des écoles. À ajouter : modèles versionnés, choix à l’inscription, échéances individuelles, ventilation, reports/dérogations, remises, annulations/remboursements tracés, crédits, rappels et prévisualisation.

Ce dépôt contient le backend. Le frontend Angular 20 existant a été localisé dans `/Users/franckyaj/developpement/saas/schoool/gestion_ecole_front` : l’intégration étend ses écrans de frais et son formulaire d’inscription, avec des composants dédiés et les conventions Tailwind existantes.

## Modèle et relations

```mermaid
erDiagram
    TuitionFeeType ||--o{ PaymentPlan : autorise
    TuitionFee ||--o{ StudentFeeCharge : facture
    PaymentPlan ||--o{ StudentPaymentSchedule : applique_une_version
    Enrollment ||--o{ StudentPaymentSchedule : confirme
    StudentFeeCharge ||--|| StudentPaymentSchedule : detaille
    StudentPaymentSchedule ||--|{ StudentPaymentInstallment : contient
    TuitionPayment ||--o{ PaymentAllocation : ventile
    StudentPaymentInstallment ||--o{ PaymentAllocation : recoit
    TuitionPayment ||--o{ PaymentReversal : corrige
    StudentPaymentSchedule ||--o{ FinancialEvent : historise
```

La créance et le paiement existants sont conservés. Une modalité `PaymentPlan` est une version immuable, spécialisée facultativement par frais/grille, année, classe/niveau et type d’inscription (`NEW`/`RENEWAL`). Une modification crée une nouvelle version ; désactiver une version empêche les nouveaux choix sans altérer les échéanciers existants. Un choix explicite prime sur le défaut le plus spécifique.

Une créance possède un seul échéancier ; celui-ci conserve la version du modèle, le brut, la remise et le net facturé. Un acompte est une échéance du net, jamais un frais supplémentaire. Les échéances ont un montant, une date éventuellement en attente du versement d’acompte, une grâce et une condition de confirmation. Les ventilations relient paiements et échéances. Les remboursements/annulations sont des écritures compensatrices ; les paiements et reçus restent immuables. Les événements conservent auteur, motif, date et avant/après. Une clé d’idempotence et le verrou de créance protègent les mutations.

Le statut de règlement (`PENDING`, `PARTIALLY_PAID`, `PAID`, `CANCELLED`, `WAIVED`) est séparé du retard et du report. `OVERDUE` est un filtre de retard, pas un remplacement de `PARTIALLY_PAID`.

## Workflows et inscription

1. Charger les frais applicables et les modalités compatibles ; prévisualiser sans créer d’inscription ni d’écriture financière.
2. Sélectionner la modalité, appliquer les réductions autorisées et calculer un échéancier dont la somme est exactement le net.
3. Dans une transaction : verrouiller année/salle, créer l’inscription et les créances, figer les échéanciers, enregistrer/ventiler les paiements initiaux, contrôler le minimum exigé et les validations de report, puis confirmer. Tout échec annule l’ensemble.
4. Sans modalité configurée, conserver le comportement historique : intégralité ou avance explicitement acceptée et positive. Une modalité différée peut autoriser zéro paiement immédiat.
5. Encaisser sur une ou plusieurs échéances, automatiquement de la plus ancienne à la plus récente, ou manuellement avec permission dédiée. Le paiement anticipé est autorisé. Un trop-perçu explicitement accepté devient un crédit traçable, jamais une échéance négative.
6. Reporter ou rééchelonner seulement le restant dû, sans réécrire les paiements ; justifier et journaliser toute remise, exemption, annulation et dérogation. Un remboursement rouvre la part concernée, sauf obligation annulée.
7. Évaluer les retards après la grâce et créer les rappels internes selon la configuration de l’école, avec déduplication et contrôle des liens parent-enfant. Aucune pénalité automatique.

## Calculs et conventions

- `BigDecimal`, deux décimales au maximum, devise homogène par transaction. Arrondis déterministes et reliquat affecté à la dernière tranche calculée ; un échéancier fixe incohérent est refusé.
- Dates : fixes, relatives à l’inscription, à la rentrée, à la confirmation, à la première/précédente échéance et au règlement de l’acompte. Les jours 29–31 sont rabattus au dernier jour valide du mois.
- Fractionnement annuel : le total de la grille est réparti. Récurrence réelle : le montant de la grille est le prix d’une période et le total individuel dépend du nombre d’occurrences ; distinction explicite dans le modèle.
- Une inscription tardive ne produit pas de date impossible ; les règles relatives partent de son contexte réel. Une échéance fixe déjà passée reste visible comme exigible, sans inventer de prorata. Les proratas/remises relèvent d’une décision explicite et tracée.
- Les impayés d’années antérieures restent attachés à leur année et ne sont ni recréés ni effacés à la réinscription.

## Migrations

V23 : modalités versionnées, échéanciers/échéances, allocations, corrections financières, événements, idempotence, crédits et rappels ; contraintes de périmètre et de montants. Reprise des créances existantes en une échéance au montant/date historiques et ventilation de chaque paiement existant. Aucun changement de montant ou de reçu historique. Les vues des soldes prennent en compte les corrections, et les totaux existants sont raccordés à ces vues.

Les champs d’inscription nouveaux sont facultatifs. Les API historiques continuent de fonctionner et leurs paiements alimentent aussi les ventilations. La migration n’applique aucune modalité nouvelle rétroactivement.

## API proposée

Préfixe établissement `/api/v1/establishments/{establishmentId}` :

| Méthode | Ressource | Objet / permission |
|---|---|---|
| GET / POST | `/payment-plans` | Consulter/créer une version, `can_payment_plan_read/create` |
| DELETE | `/payment-plans/{planId}` | Désactiver pour les nouveaux choix, `can_payment_plan_delete` |
| POST | `/school-years/{academicYearId}/enrollment-finance/preview` | Frais, choix, minimum et tranches calculés sans écriture |
| POST existant | `/school-years/{academicYearId}/enrollments` | Sélections financières facultatives ; permission de dérogation pour remise/report approuvé/exception |
| GET | `/school-years/{academicYearId}/payment-installments` | Filtres classe/élève/type/date/statut/retard et pagination |
| GET | `/school-years/{academicYearId}/students/{studentId}/financial-summary` | Dossier financier, net payé, exigible, futur, historique |
| POST | `/school-years/{academicYearId}/students/{studentId}/payment-batches` | Versement multi-échéances, affectation, idempotence |
| POST | `/school-years/{academicYearId}/students/{studentId}/payment-schedules/{chargeId}/adjustments` | Report, rééchelonnement, remise, exonération, annulation ; motif et permission dédiée |
| POST | `/school-years/{academicYearId}/payments/{paymentId}/reversals` | Remboursement/annulation total ou partiel, permission dédiée |
| GET | `/school-years/{academicYearId}/students/{studentId}/payment-schedules/{chargeId}/events` | Historique des opérations |
| GET / PUT | `/payment-reminder-settings` | Configuration des rappels |
| GET | `/payment-notifications` | Notifications de l’administration |
| GET | `/api/v1/guardian/payment-notifications` | Notifications des seuls enfants actuellement liés |

Chaque route vérifie permission explicite `can_<entity>_<action>`, licence, année et établissement. UUID/corps invalide `400`, authentification `401`, permission/licence `403`, ressource étrangère ou absente `404`, doublon/état incompatible/idempotence avec contenu différent `409`. Contrats et exemples détaillés dans `doc-api.md` et `swagger.yaml` pendant l’implémentation.

## Plan progressif et risques

1. Migrations et moteur de calcul déterministe ; tests des montants/dates/acompte/périodicité.
2. Modèles, prévisualisation et génération transactionnelle à l’inscription, avec compatibilité historique.
3. Affectations, paiements groupés, idempotence, corrections et dérogations ; tests de concurrence/isolation/rollback.
4. Dossier financier, recherche paginée et rappels internes ; raccordement des vues existantes.
5. Composants Angular du projet fourni : configuration des modalités, étape financière de l’inscription, liste des échéances et dossier financier ; tests/build frontend.
6. Documentation API complète, tests ciblés puis vérification Maven Java 21.

Risques principaux : double comptage des acomptes/crédits/remboursements ; arrondis ; écritures concurrentes ; données historiques ; choix ambigus de modèle ; fuseau de l’établissement ; dates relatives à un événement encore absent ; dérogations sans autorité. Les contrôles portent sur les résultats comptables, les droits et les transactions, avec conservation des écritures d’origine. Une validation hiérarchique n’est pas auto-attribuée : elle exige une habilitation distincte et un motif. Les modifications du frontend sont préparées et testées sur une copie, puis reportées uniquement sur les fichiers concernés, sans écraser ses autres changements en cours.

## Modèles de paiement (V30)

- Portée : `tuition_payment_plan_classes` et `tuition_payment_plan_students` remplacent la classe unique. Les deux listes forment une union ; vides, elles visent tous les élèves. Un élève nommé l’emporte sur toute autre spécialisation.
- `partialPaymentPolicy` et `discountOffer` sont ajoutés aux règles JSON. Les échéanciers antérieurs, sans ces champs, gardent le comportement historique : versement partiel accepté, aucune remise.
- Montant attendu : reste de la plus proche échéance active, ou minimum d’inscription encore dû s’il est plus faible. Le contrôle est dans `TuitionPaymentRecorder`, donc commun à tous les encaissements ; l’imputation d’un crédit en est exclue.
- Dérogation immédiate : motif et permission `can_payment_schedule_override`, tracés par l’événement `PARTIAL_PAYMENT_DEROGATION`. `REFUSED` n’admet aucune dérogation.
- `fee-collections` crée, dans une seule transaction, la créance manquante, l’éventuel frais « Autres », la remise et le paiement.
