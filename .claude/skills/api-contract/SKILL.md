---
name: api-contract
description: Créer, mettre à jour ou vérifier doc-api.md et swagger.yaml à partir des endpoints réels, DTO, validations, erreurs, permissions, contextes établissement/année et licences.
argument-hint: "<endpoint, module ou fichiers modifiés>"
---

# Documenter un contrat REST

Périmètre : $ARGUMENTS

1. Lire le contrôleur et ses DTO, puis les services, validations et gestionnaires d'exceptions associés. Consulter les tests pour les exemples et les codes d'erreur.
2. Pour chaque opération concernée, relever méthode HTTP, chemin complet `/api/v1`, paramètres et défauts, corps obligatoire/facultatif, champs requis/nullables et format de réponse.
3. Relever authentification, permissions `can_*`, contexte établissement/année, licence et lien de propriété éventuels. Distinguer droit plateforme et droit local ; ne pas présenter un rôle comme autorisation suffisante.
4. Mettre à jour la section correspondante de `doc-api.md` et les opérations/schémas concernés dans `swagger.yaml`. Respecter la structure existante, vérifier les références partagées avant de les modifier et ne pas réécrire les sections sans rapport.
5. Inclure les codes HTTP et erreurs réellement observables, les effets transactionnels utiles et des exemples cohérents avec les validations. Employer des données fictives, aucun secret réel.
6. Vérifier que les exemples et les deux documents décrivent le code final. Si le contrat n'a pas changé, le constater sans imposer une modification documentaire artificielle. Dans une mission documentaire, ne pas modifier les endpoints ni les règles métier.
