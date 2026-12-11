# Ordre facultatif de paiement des types de frais

## Architecture et composants impactés

L’analyse du README et des modules `tuition`, `enrollments` et `guardians` montre que le catalogue de types est partagé par les années d’un établissement. Les créances sont individuelles et annuelles. Les échéanciers figent les règles choisies à l’inscription ; les allocations et leurs corrections produisent les soldes nets. `TuitionPaymentRecorder` est le point commun des encaissements simples, groupés, à l’inscription et par crédit. Aucun opérateur de paiement externe n’est actuellement intégré.

La configuration appartient donc à l’établissement, et le rang ainsi que le caractère bloquant au type de frais. Les permissions existantes `can_tuition_fee_type_read/update` suffisent ; elles ne permettent pas de renommer les types système. Le minimum obligatoire à l’inscription reste une propriété des modalités, indépendante du caractère bloquant.

## Validation commune

`PaymentOrder.evaluate` est la règle pure. `PaymentOrderService` charge les créances de l’élève et de l’année concernés, le catalogue de l’établissement, les échéances et les paiements nets. Il exclut les créances annulées ou exonérées. Les frais sans créance individuelle ne constituent pas une obligation applicable. Les frais de même rang ne se bloquent pas entre eux. Les frais facultatifs facturés peuvent être bloquants si cela a été configuré explicitement.

`FULL_PAYMENT` utilise le net restant, après remises et corrections. `DUE_INSTALLMENTS` utilise le solde de chaque échéance active dont `dueOn` est antérieur ou égal à la date locale de l’établissement. La grâce concerne les retards, sans changer l’exigibilité ; un report change effectivement `dueOn`. Les échéances en attente de date, notamment après acompte, ne sont pas encore exigibles. En mode intégral elles restent couvertes par le solde total.

Le validateur est appelé dans le recorder avant tout enregistrement. Les versements d’un lot et les paiements d’inscription sont traités par priorité, puis vérifiés successivement ; les paiements précédents du même lot peuvent donc satisfaire les prérequis. Une tentative invalide annule la transaction entière. Les remboursements peuvent rétablir les blocages, sans modifier les paiements suivants déjà reçus. Une relecture des vues recalcule les possibilités sans cache financier.

Les mutations financières verrouillent l’élève avant les créances pour empêcher qu’un remboursement concurrent change les prérequis pendant un encaissement. Les opérations touchant aussi l’inscription prennent le verrou d’année avant celui d’élève. Les modifications administratives de configuration sont sérialisées par le verrou existant d’établissement, avec contrôle de version et catalogue complet pour éviter les écrasements concurrents. Le validateur lit une configuration cohérente en une seule requête SQL ; une modification administrative prend effet sur les validations suivantes, sans réécrire les écritures historiques.

## Migration et interface

V24 désactive la fonctionnalité pour tous les établissements existants et futurs, conserve tous les montants et reçus, et donne un rang déterministe aux types existants. Un nouveau type est ajouté en fin de catalogue. Les types sont bloquants par défaut ; cela n’a aucun effet tant que l’ordre n’est pas activé.

L’interface Angular existante dans `/Users/franckyaj/developpement/saas/schoool/gestion_ecole_front` reçoit deux composants : configuration dans Finance > Types de frais et affichage réutilisable des prérequis. Les flèches sont accessibles au clavier, le rang est explicite et l’enregistrement demande confirmation. Les listes de frais et dossiers financiers exposent les mêmes décisions serveur. Les encaissements individuels bloqués et les affectations manuelles interdites sont désactivés ; les lots automatiques peuvent régler les prérequis puis les suivants. Les mutations réussies rechargent les données.

Les contrats détaillés et les erreurs sont dans `doc-api.md` et `swagger.yaml`.
