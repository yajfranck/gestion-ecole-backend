---
paths:
  - "src/main/java/**/*.java"
  - "src/main/resources/application*.yaml"
  - "src/test/java/**/*.java"
---

# Sécurité, établissements et licences

- Vérifier les permissions fonctionnelles avec `@PreAuthorize` sur chaque méthode REST sensible et `hasAuthority('can_<entity>_<action>')`. Ne pas déplacer ces permissions dans une liste d'URL de la chaîne de filtres.
- L'authentification, le périmètre de données et la licence sont des contrôles distincts. Ne pas les supprimer sous prétexte qu'une permission existe.
- `ADMIN` et `ESTABLISHMENT_ADMIN` ne sont pas des passe-droits. Le périmètre plateforme est explicite via `security_role_scopes` ; il n'accorde pas automatiquement une permission.
- Préserver la relecture en base des autorités et la révocation effective à la requête suivante ; vérifier `ScopedJwtAuthenticationConverter` et `CallerScopeService` quand nécessaire.
- Pour chaque identifiant reçu, vérifier son appartenance à l'établissement, à l'année et aux parents hiérarchiques concernés. Les repositories doivent borner leurs requêtes ; filtrer seulement après chargement ne suffit pas pour une liste paginée.
- Un tuteur accède uniquement aux enfants auxquels il est activement lié. Les pièces jointes et liens pédagogiques restent privés.
- Appliquer fonctionnalités, périodes, suspensions et quotas de licence existants à tous les comptes concernés. Ne pas inventer d'essai, de licence ou de quota par défaut.
- Conserver uniquement les routes publiques explicitement prévues, vérifier les flux d'authentification et d'invitation concernés avant modification.
- Secrets dans l'environnement, jamais dans les fichiers versionnés ni les exemples réels. Aucun log de mot de passe, token, secret SMTP ou donnée personnelle inutile.
- Tester accès autorisé, absence de permission, autre établissement/année et, selon la fonctionnalité, absence de licence ou de lien tuteur.
