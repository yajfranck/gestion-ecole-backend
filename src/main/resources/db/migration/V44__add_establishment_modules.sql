-- Réglage des modules par école. Sans ligne, un module est actif : les écoles existantes ne changent pas.
CREATE TABLE establishment_modules (
    establishment_id UUID NOT NULL,
    module VARCHAR(40) NOT NULL,
    enabled BOOLEAN NOT NULL,
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_establishment_modules PRIMARY KEY (establishment_id, module),
    CONSTRAINT fk_establishment_modules_establishment FOREIGN KEY (establishment_id) REFERENCES establishments (id)
);

INSERT INTO security_permissions (id, code, description) VALUES
    ('d7e3a5b8-52c4-4f0a-9c31-000000000001', 'can_establishment_module_read', 'Read the modules enabled for each establishment'),
    ('d7e3a5b8-52c4-4f0a-9c31-000000000002', 'can_establishment_module_update', 'Enable or disable modules for one or more establishments');
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.establishment_id IS NULL AND r.code = 'ADMIN'
    AND p.code IN ('can_establishment_module_read', 'can_establishment_module_update');
