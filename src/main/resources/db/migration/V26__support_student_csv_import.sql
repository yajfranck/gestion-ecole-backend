-- Un tuteur importé sans e-mail n'a pas d'accès au portail ; les e-mails renseignés restent uniques.
ALTER TABLE guardians ALTER COLUMN email DROP NOT NULL;

INSERT INTO security_permissions(id,code,description) VALUES
('d1057c1d-7dc7-478f-9500-000000000027','can_student_import','Import enrolled students and guardians from a CSV file, leaving applicable fees outstanding');
INSERT INTO security_role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.code='ESTABLISHMENT_ADMIN' AND p.code='can_student_import';

-- Suivi des imports asynchrones. Le fichier CSV, qui contient des données personnelles, n'est jamais conservé.
CREATE TABLE student_imports (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    academic_year_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL,
    total_rows INTEGER NOT NULL,
    imported_count INTEGER NOT NULL DEFAULT 0,
    invitation_count INTEGER NOT NULL DEFAULT 0,
    failed_invitation_count INTEGER NOT NULL DEFAULT 0,
    failure_code VARCHAR(32),
    requested_by VARCHAR(254) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE,
    finished_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_student_import_status CHECK (status IN ('PENDING','PROCESSING','COMPLETED','FAILED')),
    CONSTRAINT fk_student_import_year FOREIGN KEY (academic_year_id, establishment_id)
        REFERENCES academic_years (id, establishment_id)
);
CREATE INDEX idx_student_imports_year ON student_imports (establishment_id, academic_year_id);

CREATE TABLE student_import_errors (
    import_id UUID NOT NULL,
    position INTEGER NOT NULL,
    line_number INTEGER NOT NULL,
    column_name VARCHAR(40),
    code VARCHAR(40) NOT NULL,
    message VARCHAR(500) NOT NULL,
    PRIMARY KEY (import_id, position),
    CONSTRAINT fk_student_import_error_import FOREIGN KEY (import_id) REFERENCES student_imports (id) ON DELETE CASCADE
);
