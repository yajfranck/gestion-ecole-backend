-- Administrateurs techniques : mêmes droits que ADMIN, sauf créer, désactiver ou réactiver un administrateur technique.
CREATE TABLE technical_administrators (
    id UUID PRIMARY KEY,
    first_name VARCHAR(100) NOT NULL,
    last_name VARCHAR(100) NOT NULL,
    email VARCHAR(100) NOT NULL UNIQUE,
    user_account_id UUID UNIQUE,
    enabled BOOLEAN NOT NULL,
    invitation_token_hash VARCHAR(64) UNIQUE,
    invitation_expires_at TIMESTAMP WITH TIME ZONE,
    created_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_technical_administrators_account FOREIGN KEY (user_account_id) REFERENCES security_user_accounts (id)
);

INSERT INTO security_permissions (id, code, description) VALUES
    ('c4a91e36-54b0-4d27-8e54-000000000001', 'can_technical_admin_read', 'Read platform technical administrators'),
    ('c4a91e36-54b0-4d27-8e54-000000000002', 'can_technical_admin_create', 'Invite a platform technical administrator'),
    ('c4a91e36-54b0-4d27-8e54-000000000003', 'can_technical_admin_update', 'Disable or reactivate a platform technical administrator');

INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.establishment_id IS NULL AND r.code = 'ADMIN'
    AND p.code IN ('can_technical_admin_read', 'can_technical_admin_create', 'can_technical_admin_update');

INSERT INTO security_roles (id, code, name, description, enabled) VALUES
    ('c4a91e36-54b0-4d27-8e54-000000000010', 'PLATFORM_TECHNICAL_ADMIN', 'Administrateur technique',
     'Droits du super administrateur, sauf la gestion des administrateurs techniques', TRUE);
INSERT INTO security_role_scopes (role_id, scope_code) VALUES ('c4a91e36-54b0-4d27-8e54-000000000010', 'PLATFORM');

-- Copie des droits réels de ADMIN, y compris ceux ajoutés ou retirés depuis l'application.
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT 'c4a91e36-54b0-4d27-8e54-000000000010', rp.permission_id
FROM security_role_permissions rp
    JOIN security_roles r ON r.id = rp.role_id
    JOIN security_permissions p ON p.id = rp.permission_id
WHERE r.establishment_id IS NULL AND r.code = 'ADMIN'
    AND p.code NOT IN ('can_technical_admin_create', 'can_technical_admin_update');
