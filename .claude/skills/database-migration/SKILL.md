---
name: database-migration
description: Concevoir une migration Flyway ou une évolution JPA/PostgreSQL pour le backend scolaire, préserver les données et vérifier contraintes, index et isolation des établissements.
argument-hint: "<évolution du schéma ou de la persistance>"
---

# Faire évoluer la persistance

Demande : $ARGUMENTS

1. Examiner les migrations de production et locales, le schéma existant, les entités, repositories et tests proches. Vérifier les versions libres dans les deux répertoires Flyway.
2. Décrire données existantes, contraintes à ajouter, nullabilité, références et invariants établissement/année. Distinguer valeur de reprise justifiée et décision métier à demander.
3. Créer une migration incrémentale compatible PostgreSQL ; ne pas réécrire une migration appliquée, effacer l'historique, insérer de données de test en production ni contourner Flyway.
4. Aligner ports, adaptateurs, entités, index et transactions. Borner les requêtes par le contexte autorisé ; vérifier pagination et unicité en concurrence selon le besoin.
5. Tester le résultat sur les données historiques concernées et les contraintes nouvelles. Utiliser H2 pour les contrôles locaux disponibles et PostgreSQL pour les éléments spécifiques si l'environnement existe. Déclarer explicitement la limite si PostgreSQL n'a pas été exécuté.
6. Documenter les prérequis opérationnels et l'impact ; ne pas appliquer une migration à une base partagée ou de production sans autorisation explicite.
