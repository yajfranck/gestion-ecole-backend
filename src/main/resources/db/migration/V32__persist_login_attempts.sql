-- Échecs de connexion communs à toutes les instances du backend et conservés au redémarrage.
-- login_hash : SHA-256 de l'identifiant normalisé ; l'identifiant saisi n'est jamais enregistré.
CREATE TABLE login_attempts (
    login_hash VARCHAR(64) PRIMARY KEY,
    failure_count INTEGER NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_login_attempts_count CHECK (failure_count > 0)
);
CREATE INDEX idx_login_attempts_expiry ON login_attempts (expires_at);
