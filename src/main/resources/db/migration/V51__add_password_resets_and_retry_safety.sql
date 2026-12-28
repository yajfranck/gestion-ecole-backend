-- Réinitialisation du mot de passe par lien à usage unique. L'adresse est figée : un identifiant modifié annule le lien.
CREATE TABLE password_resets (
    id UUID PRIMARY KEY,
    user_account_id UUID NOT NULL,
    email VARCHAR(254) NOT NULL,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_password_resets_user
        FOREIGN KEY (user_account_id) REFERENCES security_user_accounts (id) ON DELETE CASCADE
);

CREATE INDEX idx_password_resets_account ON password_resets (user_account_id, created_at);
CREATE INDEX idx_password_resets_expiry ON password_resets (expires_at);

-- Renseigné quand le jeton est remplacé par un renouvellement, et non par une déconnexion.
ALTER TABLE security_refresh_tokens ADD COLUMN rotated_at TIMESTAMP WITH TIME ZONE;

-- Identifiant choisi par le client : un message renvoyé après un délai dépassé n'est pas doublé.
ALTER TABLE conversation_messages ADD COLUMN client_message_id UUID;
CREATE UNIQUE INDEX uq_conversation_messages_client_id ON conversation_messages (sender_account_id, client_message_id);
