---
name: security-review
description: Examiner la sécurité backend, les permissions Spring Security, les autorités JWT relues en base, les frontières entre écoles et années, les licences et les accès des tuteurs.
argument-hint: "<module, fichiers ou scénario d'accès>"
---

# Examiner les autorisations

Périmètre : $ARGUMENTS

1. Lire la documentation pertinente et les règles `security-tenancy.md`. Identifier le chemin complet : HTTP → contrôleur → service → repository → fichier ou données retournées.
2. Relever par action : authentification, permission `can_*`, portée plateforme/établissement, année obligatoire éventuelle, appartenance de la ressource, lien de propriété/tuteur et fonctionnalité de licence.
3. Examiner `SecurityConfiguration`, `ScopedJwtAuthenticationConverter`, `CallerScopeService` et les services d'accès existants selon le changement. Vérifier l'effet d'une révocation en base, sans faire confiance aux seules autorités du token.
4. Chercher les accès directs par identifiant non bornés, listes/paginations qui fuient des données, droits déduits d'un nom de rôle, délégations trop larges, téléchargements publics et secrets dans les erreurs/logs.
5. Vérifier des scénarios concrets : utilisateur autorisé, non authentifié, permission absente/révoquée, autre école/année, ressource enfant incohérente, licence absente/inactive, tuteur non lié. Respecter les codes d'erreur du contrat.
6. Pour une revue, rester en lecture seule et rapporter uniquement des constats étayés : gravité, fichier/ligne, scénario, impact et correction proposée. Distinguer vulnérabilité démontrée et vérification manquante. Ne pas modifier le code sans mission de correction.
