-- Le parent choisit une classe de l'école. requested_level garde son libellé au moment de la demande ;
-- les demandes déjà saisies en texte libre restent lisibles, sans classe liée.
ALTER TABLE admission_requests ADD COLUMN requested_class_id UUID;
ALTER TABLE admission_requests ALTER COLUMN requested_level SET DATA TYPE VARCHAR(210);
ALTER TABLE admission_requests ADD CONSTRAINT fk_admission_requests_class
    FOREIGN KEY (requested_class_id, establishment_id) REFERENCES school_classes (id, establishment_id);
CREATE INDEX idx_admission_requests_class ON admission_requests (requested_class_id);
