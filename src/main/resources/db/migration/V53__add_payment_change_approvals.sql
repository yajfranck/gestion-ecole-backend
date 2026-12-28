-- Double validation des opérations financières sensibles demandées par la caisse.
CREATE TABLE payment_change_requests (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    kind VARCHAR(20) NOT NULL,
    status VARCHAR(16) NOT NULL,
    -- Objet visé (modèle, créance, paiement…) : une seule demande en attente par objet.
    target_key VARCHAR(120) NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    title VARCHAR(400) NOT NULL,
    details_json TEXT NOT NULL,
    payload_json TEXT NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    requested_by VARCHAR(254) NOT NULL,
    requested_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reviewed_by VARCHAR(254),
    reviewed_at TIMESTAMP WITH TIME ZONE,
    review_comment VARCHAR(1000),
    result_id UUID,
    CONSTRAINT fk_payment_change_school FOREIGN KEY (establishment_id) REFERENCES establishments(id),
    CONSTRAINT uq_payment_change_key UNIQUE (establishment_id, idempotency_key),
    CONSTRAINT ck_payment_change_kind CHECK (kind IN ('PAYMENT_PLAN', 'COLLECTION', 'ADJUSTMENT', 'REVERSAL', 'CREDIT_REFUND')),
    CONSTRAINT ck_payment_change_status CHECK (status IN ('PENDING', 'APPLIED', 'REJECTED'))
);
CREATE INDEX idx_payment_change_list ON payment_change_requests(establishment_id, status, requested_at);

-- Sans ligne, la double validation est active et seul l'administrateur valide.
CREATE TABLE payment_change_settings (
    establishment_id UUID PRIMARY KEY,
    approval_required BOOLEAN NOT NULL,
    delegate_employee_id UUID,
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_payment_change_settings_school FOREIGN KEY (establishment_id) REFERENCES establishments(id),
    CONSTRAINT fk_payment_change_settings_delegate FOREIGN KEY (delegate_employee_id) REFERENCES employees(id)
);
CREATE INDEX idx_payment_change_delegate ON payment_change_settings(delegate_employee_id);

INSERT INTO security_permissions(id, code, description) VALUES
('d1057c1d-7dc7-478f-9530-000000000001', 'can_payment_change_create', 'Request a sensitive financial operation'),
('d1057c1d-7dc7-478f-9530-000000000002', 'can_payment_change_read', 'Read requested financial operations'),
('d1057c1d-7dc7-478f-9530-000000000003', 'can_payment_change_review', 'Approve or reject requested financial operations'),
('d1057c1d-7dc7-478f-9530-000000000004', 'can_payment_change_settings_update', 'Configure double validation and its delegate');

INSERT INTO security_role_permissions(role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE (r.code = 'ESTABLISHMENT_ADMIN' AND r.establishment_id IS NULL AND p.code IN ('can_payment_change_create',
        'can_payment_change_read', 'can_payment_change_review', 'can_payment_change_settings_update'))
    OR (r.id = 'b2d7c1f4-52a0-4c1e-8b20-000000000001' AND p.code IN ('can_payment_plan_read',
        'can_payment_change_create', 'can_payment_change_read'));
