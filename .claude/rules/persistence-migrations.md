---
paths:
  - "src/main/resources/db/**/*.sql"
  - "src/main/java/**/infrastructure/persistence/**/*.java"
  - "src/main/java/**/domain/*Repository.java"
  - "src/test/java/**/*MigrationTests.java"
  - "src/test/java/**/*Flyway*.java"
---

# Persistance et migrations

- PostgreSQL est la base cible ; H2 en mode PostgreSQL sert au développement local et à certains tests. Une réussite H2 ne prouve pas la compatibilité PostgreSQL.
- Avant de nommer une migration, lister `db/migration` ET `db/migration-local`, puis choisir la prochaine version libre. Ne pas figer ce numéro dans une règle ou compétence.
- Ne pas réécrire une migration déjà appliquée sur une base partagée. Ajouter une migration incrémentale ; aucun `clean`, reset de base, réparation de checksum ou désactivation Flyway pour contourner un échec.
- Garder les données de développement dans `migration-local`. Aucune donnée métier fictive ni secret dans les migrations de production.
- Conserver références, inscriptions, créances, paiements et historiques. Si une reprise demande une décision métier, signaler les prérequis et ne pas inventer d'affectation.
- Aligner contraintes SQL, types Java, nullabilité et mappings JPA ; le profil local utilise `ddl-auto: validate`.
- Les contraintes et clés étrangères doivent préserver les liens établissement/année/classe/salle. Vérifier unicité, concurrence et index sur les requêtes nouvelles.
- Tester la migration et la non-régression des données touchées. Utiliser l'infrastructure disponible ; ne pas ajouter une dépendance de test systématiquement.
