---
paths:
  - "src/test/**/*.java"
  - "pom.xml"
  - ".claude/scripts/**"
---

# Tests et environnement

- Utiliser Java 21 via `bash .claude/scripts/maven.sh`. Sur macOS, le script utilise `/usr/libexec/java_home -v 21` si le JAVA_HOME courant ne convient pas.
- Identifier les tests existants proches de la fonctionnalité avant d'en créer. Suivre JUnit Jupiter, les assertions et les fixtures déjà utilisées ; vérifier les imports effectifs de Spring Boot 4 dans les tests voisins.
- Tests unitaires pour invariants du domaine et services ; tests HTTP pour validation, statuts et autorisations ; tests de persistance/migration pour contraintes et reprises de données.
- Réutiliser notamment `LicensedEstablishmentFixture` quand approprié ; des fixtures licenciées ne remplacent pas un scénario d'absence de licence.
- Vérifier les frontières d'accès avec deux établissements/années et des identifiants croisés ; ne pas se contenter d'assertions d'annotations.
- Pour les finances, vérifier les soldes, paiements partiels, arrondis et annulations transactionnelles ; pour les emplois du temps, les conflits de ressources et la copie atomique.
- Éviter temps réel, hasard et ordre d'exécution lorsque ces facteurs rendent les tests instables. Ne pas écrire de test qui recopie seulement l'implémentation.
- Lancer d'abord les suites concernées ; élargir aux régressions utiles si sécurité, persistance ou contrats transversaux changent. Ne pas ignorer, désactiver ou supprimer un test en échec.
- Rapporter la commande, le résultat et les limites réelles ; ne pas annoncer de validation PostgreSQL si seul H2 a tourné.
