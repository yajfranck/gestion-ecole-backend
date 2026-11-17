---
name: backend-feature
description: Implémenter ou corriger une fonctionnalité Java Spring Boot dans le backend scolaire, avec validation, permissions, isolation des établissements, tests et documentation API.
argument-hint: "<fonctionnalité ou anomalie>"
---

# Réaliser une évolution backend

Demande : $ARGUMENTS

1. Lire README et AGENTS si ce n'est pas déjà fait pour cette tâche ; respecter le marqueur de consultation. Examiner `git status` et préserver les changements existants.
2. Repérer le module et un cas d'usage analogue : contrôleur, records DTO, gestionnaire d'exceptions, service, port de repository, adaptateur JPA, tests et migrations. Vérifier le contrat dans `doc-api.md` et `swagger.yaml`.
3. Définir le comportement attendu, les invariants, les validations et les contextes établissement/année. Conserver les comportements hors périmètre. Résoudre les choix techniques ordinaires ; demander seulement une décision métier manquante qui conditionne l'implémentation.
4. Appliquer la plus petite évolution complète en suivant les règles ciblées. Transactions sur les cas d'usage atomiques ; permissions explicites ; aucun contournement des licences, de l'appartenance des ressources ou de la révocation des droits.
5. Si le schéma change, suivre `database-migration`. Si le contrat change, suivre `api-contract`. Utiliser `security-review` pour les modifications d'accès sensibles et `backend-tests` pour la validation.
6. Déléguer une revue indépendante si utile avec des fichiers précis ; ne pas confier les mêmes fichiers en écriture à plusieurs agents.
7. Vérifier le diff, exécuter les tests concernés sous Java 21 et résumer comportement livré, fichiers principaux, vérifications et limites réelles. Ne pas créer de commit ni pousser sans demande.
