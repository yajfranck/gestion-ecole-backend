-- Logo de l'école et photo de l'élève : le fichier est dans le stockage privé, la base garde sa clé.
CREATE TABLE establishment_logos (
    establishment_id UUID PRIMARY KEY,
    storage_key VARCHAR(100) NOT NULL,
    media_type VARCHAR(100) NOT NULL,
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_establishment_logo FOREIGN KEY (establishment_id) REFERENCES establishments(id)
);
CREATE TABLE student_photos (
    student_id UUID PRIMARY KEY,
    storage_key VARCHAR(100) NOT NULL,
    media_type VARCHAR(100) NOT NULL,
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_student_photo FOREIGN KEY (student_id) REFERENCES students(id)
);

-- Null tant que l'école ne l'a pas indiqué : les inscriptions existantes ne le portent pas.
ALTER TABLE enrollments ADD COLUMN repeating BOOLEAN;

-- Code aléatoire imprimé en QR. L'état du document est relu à chaque vérification, jamais recopié ici.
CREATE TABLE document_verifications (
    code VARCHAR(40) PRIMARY KEY,
    establishment_id UUID NOT NULL,
    document_type VARCHAR(40) NOT NULL,
    subject_id UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_document_verification_subject UNIQUE (document_type, subject_id),
    CONSTRAINT fk_document_verification_school FOREIGN KEY (establishment_id) REFERENCES establishments(id)
);
