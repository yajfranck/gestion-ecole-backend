-- Compte marchand de l'école. L'argent va directement à l'école ; la clé est chiffrée par l'application.
-- Un compte remplacé est conservé : il sert encore à vérifier les paiements ouverts avec lui.
CREATE TABLE online_payment_accounts (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    encrypted_key VARCHAR(1000) NOT NULL,
    key_hint VARCHAR(8) NOT NULL,
    test_mode BOOLEAN NOT NULL,
    active BOOLEAN NOT NULL,
    created_by VARCHAR(254) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_online_payment_account_school FOREIGN KEY (establishment_id) REFERENCES establishments(id)
);
CREATE INDEX idx_online_payment_account ON online_payment_accounts(establishment_id, active);

-- Paiement demandé par un parent. Il n'entre dans les comptes de l'école qu'une fois confirmé (payment_id).
CREATE TABLE online_payments (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    academic_year_id UUID NOT NULL,
    student_id UUID NOT NULL,
    charge_id UUID NOT NULL,
    account_id UUID NOT NULL,
    fee_name VARCHAR(200) NOT NULL,
    amount NUMERIC(19, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    method_code VARCHAR(40) NOT NULL,
    status VARCHAR(16) NOT NULL,
    provider_reference VARCHAR(120),
    authorization_url VARCHAR(1000),
    issue VARCHAR(60),
    payment_id UUID,
    requested_by VARCHAR(254) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    checked_at TIMESTAMP WITH TIME ZONE NOT NULL,
    next_check_at TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE,
    resolved_by VARCHAR(254),
    resolution_note VARCHAR(500),
    CONSTRAINT uq_online_payment_reference UNIQUE (provider_reference),
    CONSTRAINT uq_online_payment_payment UNIQUE (payment_id),
    CONSTRAINT fk_online_payment_school FOREIGN KEY (establishment_id) REFERENCES establishments(id),
    CONSTRAINT fk_online_payment_year FOREIGN KEY (academic_year_id) REFERENCES academic_years(id),
    CONSTRAINT fk_online_payment_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_online_payment_account FOREIGN KEY (account_id) REFERENCES online_payment_accounts(id),
    CONSTRAINT ck_online_payment_amount CHECK (amount > 0),
    CONSTRAINT ck_online_payment_status CHECK (status IN ('PENDING', 'RECORDED', 'TO_REVIEW', 'RESOLVED', 'FAILED', 'CANCELED', 'EXPIRED')),
    CONSTRAINT ck_online_payment_recorded CHECK (status <> 'RECORDED' OR payment_id IS NOT NULL)
);
CREATE INDEX idx_online_payment_due ON online_payments(status, next_check_at);
CREATE INDEX idx_online_payment_school ON online_payments(establishment_id, status, created_at);
CREATE INDEX idx_online_payment_student ON online_payments(student_id, academic_year_id, created_at);

INSERT INTO security_permissions (id, code, description) VALUES
    ('f62a1b7e-3c42-4d0a-9e11-000000000001', 'can_guardian_payment_write', 'Pay the fees of own children online');
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.establishment_id IS NULL AND r.code = 'PARENT' AND p.code = 'can_guardian_payment_write';
