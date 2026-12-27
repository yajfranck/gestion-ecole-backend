-- Comptes parents créés en ligne : le compte n'existe qu'après ouverture du lien reçu par e-mail.
CREATE TABLE parent_registrations (
    id UUID PRIMARY KEY,
    first_name VARCHAR(100) NOT NULL,
    last_name VARCHAR(100) NOT NULL,
    email VARCHAR(254) NOT NULL,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    confirmed_at TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_parent_registrations_created ON parent_registrations (created_at);
CREATE INDEX idx_parent_registrations_email ON parent_registrations (email, created_at);

-- Sans ligne, une école ne reçoit pas de demande : les écoles existantes ne changent pas.
CREATE TABLE admission_settings (
    establishment_id UUID PRIMARY KEY,
    open BOOLEAN NOT NULL,
    instructions VARCHAR(2000),
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_admission_settings_establishment FOREIGN KEY (establishment_id) REFERENCES establishments (id)
);

-- Une pièce retirée du dossier devient inactive : les fichiers déjà reçus gardent leur libellé.
CREATE TABLE admission_document_types (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    label VARCHAR(150) NOT NULL,
    instructions VARCHAR(500),
    required BOOLEAN NOT NULL,
    sort_order INTEGER NOT NULL,
    active BOOLEAN NOT NULL,
    CONSTRAINT fk_admission_document_types_establishment FOREIGN KEY (establishment_id) REFERENCES establishments (id)
);
CREATE INDEX idx_admission_document_types_school ON admission_document_types (establishment_id, active, sort_order);

CREATE TABLE admission_requests (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    guardian_id UUID NOT NULL,
    child_first_name VARCHAR(100) NOT NULL,
    child_last_name VARCHAR(100) NOT NULL,
    child_date_of_birth DATE NOT NULL,
    requested_level VARCHAR(100) NOT NULL,
    relationship VARCHAR(16) NOT NULL,
    phone VARCHAR(40) NOT NULL,
    message VARCHAR(2000),
    status VARCHAR(24) NOT NULL,
    school_message VARCHAR(1000),
    student_id UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    submitted_at TIMESTAMP WITH TIME ZONE,
    decided_at TIMESTAMP WITH TIME ZONE,
    decided_by VARCHAR(254),
    CONSTRAINT ck_admission_requests_status CHECK (status IN
        ('DRAFT', 'SUBMITTED', 'CHANGES_REQUESTED', 'REJECTED', 'INVITED', 'JOINED', 'WITHDRAWN')),
    CONSTRAINT fk_admission_requests_establishment FOREIGN KEY (establishment_id) REFERENCES establishments (id),
    CONSTRAINT fk_admission_requests_guardian FOREIGN KEY (guardian_id) REFERENCES guardians (id),
    CONSTRAINT fk_admission_requests_student FOREIGN KEY (student_id) REFERENCES students (id)
);
CREATE INDEX idx_admission_requests_school ON admission_requests (establishment_id, status, submitted_at);
CREATE INDEX idx_admission_requests_guardian ON admission_requests (guardian_id, created_at);

CREATE TABLE admission_documents (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL,
    document_type_id UUID NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    media_type VARCHAR(100) NOT NULL,
    file_size BIGINT NOT NULL,
    storage_key VARCHAR(64) NOT NULL UNIQUE,
    uploaded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_admission_documents_request FOREIGN KEY (request_id) REFERENCES admission_requests (id),
    CONSTRAINT fk_admission_documents_type FOREIGN KEY (document_type_id) REFERENCES admission_document_types (id)
);
CREATE INDEX idx_admission_documents_request ON admission_documents (request_id);

INSERT INTO security_permissions (id, code, description) VALUES
    ('e2b6c4d8-61f5-4d1b-8a42-000000000001', 'can_admission_read', 'Read admission requests, their documents and the required file'),
    ('e2b6c4d8-61f5-4d1b-8a42-000000000002', 'can_admission_review', 'Accept, reject or return admission requests'),
    ('e2b6c4d8-61f5-4d1b-8a42-000000000003', 'can_admission_settings_update', 'Configure the admission file and open or close requests'),
    ('e2b6c4d8-61f5-4d1b-8a42-000000000004', 'can_guardian_admission_read', 'Search schools and read own admission requests'),
    ('e2b6c4d8-61f5-4d1b-8a42-000000000005', 'can_guardian_admission_write', 'Prepare and send own admission requests');
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.establishment_id IS NULL AND (
    (r.code IN ('ADMIN', 'ESTABLISHMENT_ADMIN') AND p.code IN ('can_admission_read', 'can_admission_review', 'can_admission_settings_update'))
    OR (r.code = 'PARENT' AND p.code IN ('can_guardian_admission_read', 'can_guardian_admission_write')));
