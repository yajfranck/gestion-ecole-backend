-- Moyen de paiement d'un trop-perçu gardé en avoir : sans lui, la caisse attendue serait fausse. Null : espèces.
ALTER TABLE tuition_credit_entries ADD COLUMN payment_method_code VARCHAR(40);
CREATE INDEX idx_payment_change_result ON payment_change_requests(result_id);

-- Mouvements d'argent de la caisse, attribués à la personne qui a tenu l'argent :
-- une annulation suit l'auteur du paiement, un remboursement suit celui qui l'a demandé et non son valideur.
CREATE VIEW cash_operations AS
    SELECT p.id, p.establishment_id, p.recorded_by AS cashier, p.payment_method_code, p.currency, p.amount, p.received_at AS operated_at
    FROM tuition_payments p WHERE p.payment_method_code <> 'CREDIT_BALANCE'
    UNION ALL
    SELECT r.id, r.establishment_id, CASE WHEN r.kind = 'VOID' THEN p.recorded_by ELSE COALESCE(c.requested_by, r.created_by) END,
        p.payment_method_code, p.currency, -r.amount, r.created_at
    FROM tuition_payment_reversals r JOIN tuition_payments p ON p.id = r.payment_id
        LEFT JOIN payment_change_requests c ON c.result_id = r.id AND c.kind = 'REVERSAL'
    WHERE p.payment_method_code <> 'CREDIT_BALANCE'
    UNION ALL
    SELECT e.id, e.establishment_id, COALESCE(c.requested_by, e.created_by), COALESCE(e.payment_method_code, 'CASH'), e.currency,
        e.amount, e.created_at
    FROM tuition_credit_entries e LEFT JOIN payment_change_requests c ON c.result_id = e.id AND c.kind = 'CREDIT_REFUND'
    WHERE e.kind = 'REFUND' OR e.kind = 'DEPOSIT' AND e.receipt_number LIKE 'BAT-%';

-- Une clôture n'est jamais modifiée ; elle est seulement contresignée.
CREATE TABLE cash_closings (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    cashier VARCHAR(254) NOT NULL,
    period_start TIMESTAMP WITH TIME ZONE NOT NULL,
    closed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    comment VARCHAR(1000),
    verified_by VARCHAR(254),
    verified_at TIMESTAMP WITH TIME ZONE,
    verification_comment VARCHAR(1000),
    CONSTRAINT fk_cash_closing_school FOREIGN KEY (establishment_id) REFERENCES establishments(id)
);
CREATE INDEX idx_cash_closing_list ON cash_closings(establishment_id, closed_at);
CREATE TABLE cash_closing_lines (
    closing_id UUID NOT NULL,
    payment_method_code VARCHAR(40) NOT NULL,
    payment_method_name VARCHAR(100) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    opening_float NUMERIC(14, 2) NOT NULL,
    received NUMERIC(14, 2) NOT NULL,
    returned NUMERIC(14, 2) NOT NULL,
    counted NUMERIC(14, 2) NOT NULL,
    CONSTRAINT pk_cash_closing_line PRIMARY KEY (closing_id, payment_method_code, currency),
    CONSTRAINT fk_cash_closing_line FOREIGN KEY (closing_id) REFERENCES cash_closings(id),
    CONSTRAINT ck_cash_closing_line CHECK (opening_float >= 0 AND received >= 0 AND returned >= 0 AND counted >= 0)
);
-- Clé primaire sur l'opération : elle ne peut entrer que dans une seule clôture.
CREATE TABLE cash_closing_operations (
    operation_id UUID PRIMARY KEY,
    closing_id UUID NOT NULL,
    CONSTRAINT fk_cash_closing_operation FOREIGN KEY (closing_id) REFERENCES cash_closings(id)
);
CREATE INDEX idx_cash_closing_operation ON cash_closing_operations(closing_id);

INSERT INTO security_permissions (id, code, description) VALUES
    ('f57a1b7e-3c42-4d0a-9e11-000000000001', 'can_payment_closing_create', 'Close own cash desk and read own closings'),
    ('f57a1b7e-3c42-4d0a-9e11-000000000002', 'can_payment_closing_read', 'Read every cash desk closing of the establishment'),
    ('f57a1b7e-3c42-4d0a-9e11-000000000003', 'can_payment_closing_verify', 'Countersign the cash desk closing of another person');
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE (r.establishment_id IS NULL AND r.code = 'ESTABLISHMENT_ADMIN' AND p.code IN ('can_payment_closing_create',
        'can_payment_closing_read', 'can_payment_closing_verify'))
    OR (r.id = 'b2d7c1f4-52a0-4c1e-8b20-000000000001' AND p.code = 'can_payment_closing_create');
