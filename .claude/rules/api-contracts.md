---
paths:
  - "src/main/java/**/api/**/*.java"
  - "src/main/java/**/application/**/*.java"
  - "doc-api.md"
  - "swagger.yaml"
---

# Contrats HTTP

- Examiner contrôleur, DTO, service et gestionnaire d'exceptions avant de changer un contrat.
- Respecter `/api/v1`, les routes explicites par établissement et année lorsqu'elles existent. Ne pas introduire de sélection implicite d'année.
- Valider les paramètres de chemin, requête et corps ; distinguer valeur absente, nulle ou vide selon le contrat existant, notamment pour PATCH.
- Préserver les codes HTTP et le format d'erreur existants ; ne pas exposer de détail SQL, de stacktrace ou d'information d'une autre école.
- Tout changement de route, DTO, paramètre, réponse, validation, erreur, permission ou comportement observable exige une mise à jour de `doc-api.md` et la cohérence de `swagger.yaml`.
- Décrire méthode, URL, rôle fonctionnel, paramètres et défauts, corps, réponse, codes d'erreur, permissions, périmètres, licence éventuelle et exemples représentatifs.
- Ne pas inventer de champ, de défaut, de permission ou d'exemple incompatible avec les validations. Une modification interne sans effet contractuel ne nécessite pas de retouche artificielle des docs.
