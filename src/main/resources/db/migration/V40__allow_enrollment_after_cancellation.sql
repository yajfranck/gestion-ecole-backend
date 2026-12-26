-- Une seule inscription active par élève et par année ; les inscriptions annulées restent dans l'historique.
-- La clé vaut zéro pour une inscription active et l'identifiant de la ligne une fois l'inscription annulée.
ALTER TABLE enrollments ADD COLUMN cancellation_key UUID DEFAULT '00000000-0000-0000-0000-000000000000' NOT NULL;
UPDATE enrollments SET cancellation_key = id WHERE status = 'CANCELLED';
ALTER TABLE enrollments DROP CONSTRAINT uq_enrollments_student_year;
ALTER TABLE enrollments ADD CONSTRAINT uq_enrollments_student_year UNIQUE (student_id, academic_year_id, cancellation_key);
ALTER TABLE enrollments ADD CONSTRAINT ck_enrollments_cancellation_key CHECK (
    status = 'CANCELLED' OR cancellation_key = '00000000-0000-0000-0000-000000000000');
