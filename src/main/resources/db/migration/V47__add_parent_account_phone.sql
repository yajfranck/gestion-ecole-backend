-- Téléphone donné à la création du compte parent. Il reste vide pour les tuteurs déjà enregistrés
-- et pour les inscriptions en attente de confirmation. Le téléphone connu d'une école reste sur le lien avec l'élève.
ALTER TABLE parent_registrations ADD COLUMN phone VARCHAR(40);
ALTER TABLE guardians ADD COLUMN phone VARCHAR(40);
