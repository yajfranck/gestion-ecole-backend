-- Séances ponctuelles par lien externe, distinctes des emplois du temps récurrents.
CREATE TABLE remote_sessions (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    academic_year_id UUID NOT NULL,
    school_class_id UUID NOT NULL,
    subject_id UUID NOT NULL,
    teacher_id UUID NOT NULL,
    title VARCHAR(160) NOT NULL,
    instructions VARCHAR(2000),
    starts_at TIMESTAMP WITH TIME ZONE NOT NULL,
    ends_at TIMESTAMP WITH TIME ZONE NOT NULL,
    duration_minutes INTEGER NOT NULL,
    meeting_url VARCHAR(2000) NOT NULL,
    replay_url VARCHAR(2000),
    status VARCHAR(16) NOT NULL,
    notify_guardians BOOLEAN NOT NULL,
    created_by VARCHAR(254) NOT NULL,
    updated_by VARCHAR(254) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_remote_sessions_status CHECK (status IN ('SCHEDULED', 'CANCELLED')),
    CONSTRAINT ck_remote_sessions_duration CHECK (duration_minutes BETWEEN 5 AND 480),
    CONSTRAINT ck_remote_sessions_dates CHECK (ends_at > starts_at),
    CONSTRAINT uq_remote_sessions_scope UNIQUE (id, establishment_id),
    CONSTRAINT fk_remote_sessions_year FOREIGN KEY (academic_year_id, establishment_id)
        REFERENCES academic_years (id, establishment_id),
    CONSTRAINT fk_remote_sessions_class FOREIGN KEY (school_class_id, establishment_id)
        REFERENCES school_classes (id, establishment_id),
    CONSTRAINT fk_remote_sessions_subject FOREIGN KEY (subject_id, establishment_id)
        REFERENCES subjects (id, establishment_id),
    CONSTRAINT fk_remote_sessions_teacher FOREIGN KEY (teacher_id, establishment_id)
        REFERENCES employees (id, establishment_id)
);
CREATE INDEX idx_remote_sessions_year ON remote_sessions (establishment_id, academic_year_id, starts_at);
CREATE INDEX idx_remote_sessions_class ON remote_sessions (school_class_id, starts_at);
CREATE INDEX idx_remote_sessions_teacher ON remote_sessions (teacher_id, starts_at);

CREATE TABLE remote_session_participations (
    session_id UUID NOT NULL,
    establishment_id UUID NOT NULL,
    student_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL,
    recorded_by VARCHAR(254) NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (session_id, student_id),
    CONSTRAINT ck_remote_session_participations_status CHECK (status IN ('PRESENT', 'ABSENT')),
    CONSTRAINT fk_remote_session_participations_session FOREIGN KEY (session_id, establishment_id)
        REFERENCES remote_sessions (id, establishment_id),
    CONSTRAINT fk_remote_session_participations_student FOREIGN KEY (student_id, establishment_id)
        REFERENCES students (id, establishment_id)
);

INSERT INTO security_permissions (id, code, description) VALUES
    ('b2d7c1f4-38a0-4c1e-8b20-000000000001', 'can_remote_session_read', 'Read remote sessions and their participation'),
    ('b2d7c1f4-38a0-4c1e-8b20-000000000002', 'can_remote_session_create', 'Schedule remote sessions'),
    ('b2d7c1f4-38a0-4c1e-8b20-000000000003', 'can_remote_session_update', 'Update remote sessions and replay links'),
    ('b2d7c1f4-38a0-4c1e-8b20-000000000004', 'can_remote_session_cancel', 'Cancel remote sessions'),
    ('b2d7c1f4-38a0-4c1e-8b20-000000000005', 'can_remote_session_attendance_write', 'Record participation in remote sessions');
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.code IN ('ADMIN', 'ESTABLISHMENT_ADMIN') AND r.establishment_id IS NULL
    AND p.code IN ('can_remote_session_read', 'can_remote_session_create', 'can_remote_session_update',
        'can_remote_session_cancel', 'can_remote_session_attendance_write');
