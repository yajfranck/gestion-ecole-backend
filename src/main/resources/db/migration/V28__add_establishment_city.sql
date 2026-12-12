-- Ville imprimée sur les certificats ; inconnue pour les établissements existants, rien n'est inventé.
ALTER TABLE establishments ADD COLUMN city VARCHAR(100);
