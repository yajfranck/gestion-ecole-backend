---
name: backend-tests
description: Écrire, diagnostiquer et exécuter les tests Java du backend scolaire avec JUnit Jupiter et Java 21, notamment les contrats HTTP, autorisations, licences, transactions et migrations.
argument-hint: "<classe de test, module ou anomalie>"
---

# Valider le backend

Périmètre : $ARGUMENTS

1. Examiner les tests voisins, leurs imports, fixtures et profils. Vérifier `pom.xml` et utiliser les dépendances présentes.
2. Choisir les scénarios qui prouvent le comportement attendu : cas nominal, validation, erreurs métier et frontières de sécurité pertinentes. Pour un bug, reproduire le scénario en échec avant correction lorsque possible.
3. Écrire des tests déterministes au bon niveau, sans reproduire l'implémentation ni multiplier des mocks inutiles. Conserver les tests en échec et comprendre leur cause.
4. Vérifier Java 21 puis lancer les suites ciblées :

   ```sh
   bash .claude/scripts/maven.sh -version
   bash .claude/scripts/maven.sh -Plocal -Dtest=StudentControllerTests test
   ```

   Remplacer le nom d'exemple par les suites concernées. Pour une évolution transversale : `bash .claude/scripts/maven.sh -Plocal test`.
5. Si Maven ne peut télécharger ses dépendances, distinguer réseau/cache et problème de code. N'utiliser `-o` que si les dépendances sont disponibles. Ne pas désactiver les tests ni contourner une restriction de l'environnement ; signaler le blocage réel.
6. Si l'attachement dynamique de Mockito est interdit, inspecter la version et le chemin réellement résolus avant de proposer `-javaagent` ; ne pas inscrire un chemin personnel ou une version supposée dans le dépôt.
7. Rapporter suites exécutées, résultat et vérifications restantes. Ne pas conclure à la compatibilité PostgreSQL sur la seule base de H2.
