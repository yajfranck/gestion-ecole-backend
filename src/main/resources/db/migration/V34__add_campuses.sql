CREATE TABLE campuses (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    code VARCHAR(40) NOT NULL,
    name VARCHAR(100) NOT NULL,
    address VARCHAR(255),
    city VARCHAR(100),
    phone VARCHAR(40),
    enabled BOOLEAN DEFAULT TRUE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_campuses_establishment FOREIGN KEY (establishment_id) REFERENCES establishments (id),
    CONSTRAINT uq_campuses_establishment_code UNIQUE (establishment_id, code),
    CONSTRAINT uq_campuses_scope UNIQUE (id, establishment_id)
);

-- Rattachement facultatif : les salles existantes restent sans campus.
ALTER TABLE classrooms ADD COLUMN campus_id UUID;
ALTER TABLE classrooms ADD CONSTRAINT fk_classrooms_campus_scope
    FOREIGN KEY (campus_id, establishment_id) REFERENCES campuses (id, establishment_id);
CREATE INDEX idx_classrooms_campus ON classrooms (campus_id);

INSERT INTO security_permissions (id, code, description) VALUES
    ('c4a9b0e2-7d31-4f58-9a10-000000000001', 'can_campus_read', 'Read campuses of an establishment'),
    ('c4a9b0e2-7d31-4f58-9a10-000000000002', 'can_campus_create', 'Create campuses in an establishment'),
    ('c4a9b0e2-7d31-4f58-9a10-000000000003', 'can_campus_update', 'Update campuses of an establishment'),
    ('c4a9b0e2-7d31-4f58-9a10-000000000004', 'can_campus_delete', 'Archive campuses of an establishment');
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.code IN ('ADMIN', 'ESTABLISHMENT_ADMIN') AND r.establishment_id IS NULL
    AND p.code IN ('can_campus_read', 'can_campus_create', 'can_campus_update', 'can_campus_delete');
