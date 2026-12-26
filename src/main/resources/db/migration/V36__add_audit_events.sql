-- Journal en ajout seul. establishment_id reprend l'identifiant demandé, même refusé ou inconnu : pas de clé étrangère.
CREATE TABLE audit_events (
    id UUID PRIMARY KEY,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    establishment_id UUID,
    actor VARCHAR(254),
    action VARCHAR(100) NOT NULL,
    http_method VARCHAR(10) NOT NULL,
    route VARCHAR(300) NOT NULL,
    resource_id VARCHAR(40),
    http_status INTEGER NOT NULL,
    outcome VARCHAR(10) NOT NULL,
    request_id VARCHAR(40) NOT NULL,
    CONSTRAINT ck_audit_events_outcome CHECK (outcome IN ('SUCCESS', 'DENIED', 'FAILED'))
);
CREATE INDEX idx_audit_events_date ON audit_events (occurred_at, id);
CREATE INDEX idx_audit_events_establishment_date ON audit_events (establishment_id, occurred_at, id);

INSERT INTO security_permissions (id, code, description) VALUES
    ('c4a9b0e2-7d31-4f58-9a10-000000000006', 'can_audit_event_read', 'Read the audit log of an establishment'),
    ('c4a9b0e2-7d31-4f58-9a10-000000000007', 'can_platform_audit_event_read', 'Read the audit log of the whole platform');
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.establishment_id IS NULL
    AND (r.code IN ('ADMIN', 'ESTABLISHMENT_ADMIN') AND p.code = 'can_audit_event_read'
        OR r.code = 'ADMIN' AND p.code = 'can_platform_audit_event_read');
