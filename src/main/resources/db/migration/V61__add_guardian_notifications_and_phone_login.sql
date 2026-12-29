-- SMS par école : sans ligne, aucun SMS n'est envoyé, car chaque message est facturé.
CREATE TABLE notification_settings (
    establishment_id UUID PRIMARY KEY,
    sms_absence BOOLEAN NOT NULL,
    sms_payment_reminder BOOLEAN NOT NULL,
    sms_report_card BOOLEAN NOT NULL,
    monthly_sms_limit INTEGER NOT NULL,
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_notification_settings_school FOREIGN KEY (establishment_id) REFERENCES establishments(id),
    CONSTRAINT ck_notification_settings_limit CHECK (monthly_sms_limit BETWEEN 0 AND 100000)
);
-- File d'envoi : écrite dans la transaction métier, vidée ensuite par une tâche planifiée.
CREATE TABLE notification_messages (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    guardian_id UUID NOT NULL,
    student_id UUID NOT NULL,
    kind VARCHAR(30) NOT NULL,
    body VARCHAR(500) NOT NULL,
    dedup_key VARCHAR(160) NOT NULL,
    status VARCHAR(10) NOT NULL,
    attempts INTEGER NOT NULL,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    sent_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_notification_message UNIQUE (guardian_id, dedup_key),
    CONSTRAINT fk_notification_message_school FOREIGN KEY (establishment_id) REFERENCES establishments(id),
    CONSTRAINT fk_notification_message_guardian FOREIGN KEY (guardian_id) REFERENCES guardians(id),
    CONSTRAINT fk_notification_message_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ck_notification_message_status CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'EXPIRED'))
);
CREATE INDEX idx_notification_message_due ON notification_messages(status, next_attempt_at);
CREATE INDEX idx_notification_message_school ON notification_messages(establishment_id, created_at);

-- Numéro qui ouvre un compte parent. Distinct du téléphone de contact, que l'on peut saisir sans preuve.
CREATE TABLE phone_logins (
    user_account_id UUID PRIMARY KEY,
    phone VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_phone_login UNIQUE (phone),
    CONSTRAINT fk_phone_login_account FOREIGN KEY (user_account_id) REFERENCES security_user_accounts(id) ON DELETE CASCADE
);
CREATE TABLE phone_codes (
    id UUID PRIMARY KEY,
    user_account_id UUID NOT NULL,
    phone VARCHAR(20) NOT NULL,
    purpose VARCHAR(10) NOT NULL,
    code_hash VARCHAR(64) NOT NULL,
    attempts INTEGER NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    used BOOLEAN NOT NULL,
    CONSTRAINT fk_phone_code_account FOREIGN KEY (user_account_id) REFERENCES security_user_accounts(id) ON DELETE CASCADE,
    CONSTRAINT ck_phone_code_purpose CHECK (purpose IN ('LOGIN', 'LINK'))
);
CREATE INDEX idx_phone_code_phone ON phone_codes(phone, created_at);
CREATE INDEX idx_phone_code_created ON phone_codes(created_at);
CREATE INDEX idx_phone_code_account ON phone_codes(user_account_id);
