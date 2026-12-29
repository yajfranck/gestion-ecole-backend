-- Justification d'une absence envoyée par le tuteur, puis acceptée ou refusée par l'école.
CREATE TABLE absence_justifications (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    academic_year_id UUID NOT NULL,
    student_id UUID NOT NULL,
    starts_on DATE NOT NULL,
    ends_on DATE NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    status VARCHAR(16) NOT NULL,
    file_name VARCHAR(255),
    media_type VARCHAR(100),
    file_size BIGINT,
    storage_key VARCHAR(100),
    submitted_by VARCHAR(254) NOT NULL,
    submitted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reviewed_by VARCHAR(254),
    reviewed_at TIMESTAMP WITH TIME ZONE,
    review_comment VARCHAR(500),
    CONSTRAINT fk_absence_justification_school FOREIGN KEY (establishment_id) REFERENCES establishments(id),
    CONSTRAINT fk_absence_justification_year FOREIGN KEY (academic_year_id) REFERENCES academic_years(id),
    CONSTRAINT fk_absence_justification_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ck_absence_justification_dates CHECK (ends_on >= starts_on),
    CONSTRAINT ck_absence_justification_status CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED'))
);
CREATE INDEX idx_absence_justification_review ON absence_justifications(establishment_id, academic_year_id, status, submitted_at);
CREATE INDEX idx_absence_justification_student ON absence_justifications(student_id, academic_year_id);

INSERT INTO security_permissions (id, code, description) VALUES
    ('f56a1b7e-3c42-4d0a-9e11-000000000001', 'can_guardian_absence_write', 'Send and withdraw absence justifications for own children');
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.establishment_id IS NULL AND r.code = 'PARENT' AND p.code = 'can_guardian_absence_write';
