-- Examens officiels : une session par examen et par année, avec la liste des pièces demandées.
CREATE TABLE exam_sessions (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    academic_year_id UUID NOT NULL,
    exam_type VARCHAR(30) NOT NULL,
    name VARCHAR(120) NOT NULL,
    registration_deadline DATE,
    starts_on DATE,
    created_by VARCHAR(254) NOT NULL,
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_exam_session_name UNIQUE (academic_year_id, name),
    CONSTRAINT fk_exam_session_year FOREIGN KEY (academic_year_id, establishment_id) REFERENCES academic_years(id, establishment_id),
    CONSTRAINT ck_exam_session_type CHECK (exam_type IN ('CEP', 'BEPC', 'PROBATOIRE', 'BACCALAUREAT', 'GCE_ORDINARY', 'GCE_ADVANCED'))
);
CREATE TABLE exam_session_documents (
    id UUID PRIMARY KEY,
    session_id UUID NOT NULL,
    label VARCHAR(120) NOT NULL,
    sort_order INTEGER NOT NULL,
    CONSTRAINT uq_exam_session_document UNIQUE (id, session_id),
    CONSTRAINT fk_exam_session_document FOREIGN KEY (session_id) REFERENCES exam_sessions(id)
);
CREATE INDEX idx_exam_session_document ON exam_session_documents(session_id);
CREATE TABLE exam_candidates (
    id UUID PRIMARY KEY,
    session_id UUID NOT NULL,
    student_id UUID NOT NULL,
    candidate_number VARCHAR(40),
    center VARCHAR(120),
    series VARCHAR(40),
    submitted_on DATE,
    result VARCHAR(10) NOT NULL,
    mention VARCHAR(60),
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_exam_candidate UNIQUE (session_id, student_id),
    CONSTRAINT uq_exam_candidate_session UNIQUE (id, session_id),
    CONSTRAINT uq_exam_candidate_number UNIQUE (session_id, candidate_number),
    CONSTRAINT fk_exam_candidate_session FOREIGN KEY (session_id) REFERENCES exam_sessions(id),
    CONSTRAINT fk_exam_candidate_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ck_exam_candidate_result CHECK (result IN ('PENDING', 'ADMITTED', 'FAILED', 'ABSENT'))
);
CREATE INDEX idx_exam_candidate_student ON exam_candidates(student_id);
-- Pièces reçues ; la clé composée garantit qu'une pièce appartient bien à la session du candidat.
CREATE TABLE exam_candidate_documents (
    candidate_id UUID NOT NULL,
    document_id UUID NOT NULL,
    session_id UUID NOT NULL,
    CONSTRAINT pk_exam_candidate_document PRIMARY KEY (candidate_id, document_id),
    CONSTRAINT fk_exam_received_candidate FOREIGN KEY (candidate_id, session_id) REFERENCES exam_candidates(id, session_id),
    CONSTRAINT fk_exam_received_document FOREIGN KEY (document_id, session_id) REFERENCES exam_session_documents(id, session_id)
);
CREATE INDEX idx_exam_received_document ON exam_candidate_documents(document_id);

INSERT INTO security_permissions (id, code, description) VALUES
    ('f60a1b7e-3c42-4d0a-9e11-000000000001', 'can_exam_read', 'Read official exam sessions and candidates'),
    ('f60a1b7e-3c42-4d0a-9e11-000000000002', 'can_exam_write', 'Manage official exam sessions, candidates and results');
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.establishment_id IS NULL AND r.code = 'ESTABLISHMENT_ADMIN' AND p.code IN ('can_exam_read', 'can_exam_write');
