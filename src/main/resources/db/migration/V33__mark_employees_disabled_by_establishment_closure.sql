-- Distingue les employés fermés avec leur école de ceux désactivés individuellement.
-- Les écoles déjà fermées ne reçoivent aucun marqueur : l'origine de la désactivation est inconnue.
ALTER TABLE employees ADD COLUMN disabled_by_closure BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE employees ADD CONSTRAINT ck_employees_closure_marker CHECK (disabled_by_closure = FALSE OR enabled = FALSE);
