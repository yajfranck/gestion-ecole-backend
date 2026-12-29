-- Identité officielle de l'élève. Toutes les colonnes restent facultatives : les fiches existantes ne les portent pas.
ALTER TABLE students ADD COLUMN gender VARCHAR(10);
ALTER TABLE students ADD COLUMN place_of_birth VARCHAR(150);
ALTER TABLE students ADD COLUMN national_student_number VARCHAR(30);
ALTER TABLE students ADD CONSTRAINT ck_students_gender CHECK (gender IN ('MALE', 'FEMALE'));
-- Un matricule national identifie un seul élève par établissement ; plusieurs valeurs nulles restent permises.
ALTER TABLE students ADD CONSTRAINT uq_students_establishment_national_number UNIQUE (establishment_id, national_student_number);
