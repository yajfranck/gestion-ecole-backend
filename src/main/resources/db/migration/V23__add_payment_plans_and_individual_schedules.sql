ALTER TABLE enrollments ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE';
ALTER TABLE enrollments ADD COLUMN cancelled_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE enrollments ADD COLUMN cancelled_by VARCHAR(100);
ALTER TABLE enrollments ADD COLUMN cancellation_reason VARCHAR(1000);
ALTER TABLE enrollments ADD CONSTRAINT ck_enrollment_cancellation CHECK (
    status IN ('ACTIVE','CANCELLED') AND (status <> 'CANCELLED' OR cancelled_at IS NOT NULL AND cancelled_by IS NOT NULL AND cancellation_reason IS NOT NULL));
ALTER TABLE student_fee_charges DROP CONSTRAINT ck_student_fee_charge_amount_positive;
ALTER TABLE student_fee_charges ADD CONSTRAINT ck_student_fee_charge_amount_nonnegative CHECK (amount >= 0);
ALTER TABLE enrollments ADD CONSTRAINT uq_enrollment_financial_scope UNIQUE (id, establishment_id, student_id, academic_year_id);
ALTER TABLE tuition_payments ADD COLUMN receipt_charge_amount NUMERIC(12,2);
ALTER TABLE tuition_payments ADD COLUMN receipt_balance NUMERIC(12,2);
UPDATE tuition_payments p SET receipt_charge_amount = (SELECT c.amount FROM student_fee_charges c WHERE c.id=p.charge_id),
    receipt_balance = (SELECT c.amount FROM student_fee_charges c WHERE c.id=p.charge_id)
        - (SELECT COALESCE(SUM(previous.amount),0) FROM tuition_payments previous
            WHERE previous.charge_id=p.charge_id AND previous.receipt_number<=p.receipt_number);
ALTER TABLE tuition_payments ALTER COLUMN receipt_charge_amount SET NOT NULL;
ALTER TABLE tuition_payments ALTER COLUMN receipt_balance SET NOT NULL;
ALTER TABLE tuition_payments ADD CONSTRAINT uq_payment_financial_scope UNIQUE (id, charge_id, establishment_id, student_id);

CREATE TABLE tuition_payment_plans (
    id UUID PRIMARY KEY, establishment_id UUID NOT NULL, fee_type_id UUID NOT NULL,
    fee_id UUID, academic_year_id UUID, school_class_id UUID, enrollment_type VARCHAR(16),
    name VARCHAR(120) NOT NULL, version INTEGER NOT NULL, replaces_plan_id UUID,
    is_default BOOLEAN NOT NULL DEFAULT FALSE, enabled BOOLEAN NOT NULL DEFAULT TRUE,
    terms_json TEXT NOT NULL, created_at TIMESTAMP WITH TIME ZONE NOT NULL, created_by VARCHAR(100) NOT NULL,
    CONSTRAINT uq_payment_plan_scope UNIQUE (id, establishment_id),
    CONSTRAINT fk_plan_type FOREIGN KEY (fee_type_id, establishment_id) REFERENCES tuition_fee_types(id, establishment_id),
    CONSTRAINT fk_plan_previous FOREIGN KEY (replaces_plan_id, establishment_id) REFERENCES tuition_payment_plans(id, establishment_id),
    CONSTRAINT fk_plan_class FOREIGN KEY (school_class_id, establishment_id) REFERENCES school_classes(id, establishment_id),
    CONSTRAINT fk_plan_fee FOREIGN KEY (fee_id, establishment_id, academic_year_id) REFERENCES tuition_fee_definitions(id, establishment_id, academic_year_id),
    CONSTRAINT fk_plan_year FOREIGN KEY (academic_year_id, establishment_id) REFERENCES academic_years(id, establishment_id),
    CONSTRAINT ck_plan_enrollment_type CHECK (enrollment_type IS NULL OR enrollment_type IN ('NEW', 'RENEWAL')),
    CONSTRAINT ck_plan_version CHECK (version > 0)
);
CREATE INDEX idx_payment_plan_school_type ON tuition_payment_plans(establishment_id, fee_type_id, enabled);

CREATE TABLE student_payment_schedules (
    charge_id UUID PRIMARY KEY, establishment_id UUID NOT NULL, student_id UUID NOT NULL, academic_year_id UUID NOT NULL,
    enrollment_id UUID, plan_id UUID, legacy BOOLEAN NOT NULL, gross_amount NUMERIC(12,2) NOT NULL,
    discount_amount NUMERIC(12,2) NOT NULL DEFAULT 0, minimum_at_enrollment NUMERIC(12,2) NOT NULL,
    terms_snapshot TEXT, lifecycle VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL, created_by VARCHAR(100) NOT NULL,
    CONSTRAINT uq_student_schedule_scope UNIQUE(charge_id, establishment_id, student_id),
    CONSTRAINT fk_schedule_charge FOREIGN KEY (charge_id, establishment_id, student_id) REFERENCES student_fee_charges(id, establishment_id, student_id),
    CONSTRAINT fk_schedule_plan FOREIGN KEY (plan_id, establishment_id) REFERENCES tuition_payment_plans(id, establishment_id),
    CONSTRAINT fk_schedule_enrollment FOREIGN KEY(enrollment_id, establishment_id, student_id, academic_year_id) REFERENCES enrollments(id, establishment_id, student_id, academic_year_id),
    CONSTRAINT ck_schedule_amounts CHECK(gross_amount >= 0 AND discount_amount >= 0 AND discount_amount <= gross_amount AND minimum_at_enrollment >= 0),
    CONSTRAINT ck_schedule_lifecycle CHECK(lifecycle IN ('ACTIVE', 'CANCELLED', 'WAIVED'))
);
CREATE TABLE student_payment_installments (
    id UUID PRIMARY KEY, charge_id UUID NOT NULL, establishment_id UUID NOT NULL, student_id UUID NOT NULL,
    installment_order INTEGER NOT NULL, label VARCHAR(120) NOT NULL, original_amount NUMERIC(12,2) NOT NULL,
    amount NUMERIC(12,2) NOT NULL, due_on DATE, grace_ends_on DATE,
    required_at_enrollment BOOLEAN NOT NULL, is_deposit BOOLEAN NOT NULL DEFAULT FALSE,
    date_rule_json TEXT, lifecycle VARCHAR(16) NOT NULL DEFAULT 'ACTIVE', deferred BOOLEAN NOT NULL DEFAULT FALSE,
    settled_at TIMESTAMP WITH TIME ZONE, created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_installment_scope UNIQUE(id, charge_id, establishment_id, student_id),
    CONSTRAINT uq_installment_notification_scope UNIQUE(id, establishment_id, student_id),
    CONSTRAINT fk_installment_schedule FOREIGN KEY(charge_id, establishment_id, student_id) REFERENCES student_payment_schedules(charge_id, establishment_id, student_id),
    CONSTRAINT ck_installment_amounts CHECK(original_amount >= 0 AND amount >= 0 AND amount <= original_amount),
    CONSTRAINT ck_installment_dates CHECK(grace_ends_on IS NULL OR due_on IS NOT NULL AND grace_ends_on >= due_on),
    CONSTRAINT ck_installment_lifecycle CHECK(lifecycle IN ('ACTIVE', 'CANCELLED', 'WAIVED', 'RESCHEDULED'))
);
CREATE INDEX idx_installment_due ON student_payment_installments(establishment_id, due_on, charge_id);
CREATE TABLE tuition_payment_allocations (
    id UUID PRIMARY KEY, payment_id UUID NOT NULL, installment_id UUID NOT NULL, charge_id UUID NOT NULL,
    establishment_id UUID NOT NULL, student_id UUID NOT NULL, amount NUMERIC(12,2) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_allocation_scope UNIQUE(id, establishment_id, student_id),
    CONSTRAINT fk_allocation_payment FOREIGN KEY(payment_id, charge_id, establishment_id, student_id) REFERENCES tuition_payments(id, charge_id, establishment_id, student_id),
    CONSTRAINT fk_allocation_installment FOREIGN KEY(installment_id, charge_id, establishment_id, student_id) REFERENCES student_payment_installments(id, charge_id, establishment_id, student_id),
    CONSTRAINT fk_allocation_charge FOREIGN KEY(charge_id, establishment_id, student_id) REFERENCES student_fee_charges(id, establishment_id, student_id),
    CONSTRAINT ck_allocation_amount CHECK(amount > 0)
);
CREATE INDEX idx_allocation_installment ON tuition_payment_allocations(installment_id);
CREATE TABLE tuition_payment_reversals (
    id UUID PRIMARY KEY, payment_id UUID NOT NULL, charge_id UUID NOT NULL, establishment_id UUID NOT NULL,
    student_id UUID NOT NULL, amount NUMERIC(12,2) NOT NULL, kind VARCHAR(16) NOT NULL,
    reason VARCHAR(1000) NOT NULL, created_by VARCHAR(100) NOT NULL, created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_reversal_payment FOREIGN KEY(payment_id, charge_id, establishment_id, student_id) REFERENCES tuition_payments(id, charge_id, establishment_id, student_id),
    CONSTRAINT ck_reversal_amount CHECK(amount > 0), CONSTRAINT ck_reversal_kind CHECK(kind IN ('REFUND', 'VOID'))
);
CREATE TABLE tuition_allocation_reversals (
    id UUID PRIMARY KEY, reversal_id UUID NOT NULL REFERENCES tuition_payment_reversals(id),
    allocation_id UUID NOT NULL REFERENCES tuition_payment_allocations(id), amount NUMERIC(12,2) NOT NULL CHECK(amount > 0)
);
CREATE VIEW tuition_net_payments AS
    SELECT p.*, p.amount - COALESCE(r.reversed, 0) AS net_amount
    FROM tuition_payments p LEFT JOIN (
        SELECT payment_id, SUM(amount) AS reversed FROM tuition_payment_reversals GROUP BY payment_id
    ) r ON r.payment_id = p.id;
CREATE VIEW tuition_net_allocations AS
    SELECT a.*, a.amount - COALESCE(r.reversed, 0) AS net_amount
    FROM tuition_payment_allocations a LEFT JOIN (
        SELECT allocation_id, SUM(amount) AS reversed FROM tuition_allocation_reversals GROUP BY allocation_id
    ) r ON r.allocation_id = a.id;
CREATE VIEW tuition_installment_balances AS
    SELECT i.*, COALESCE(a.paid,0) AS paid, i.amount-COALESCE(a.paid,0) AS remaining
    FROM student_payment_installments i LEFT JOIN (
        SELECT installment_id, SUM(net_amount) AS paid FROM tuition_net_allocations GROUP BY installment_id
    ) a ON a.installment_id=i.id;
CREATE TABLE tuition_financial_events (
    id UUID PRIMARY KEY, charge_id UUID NOT NULL, establishment_id UUID NOT NULL, student_id UUID NOT NULL,
    kind VARCHAR(40) NOT NULL, reason VARCHAR(1000) NOT NULL, before_json TEXT NOT NULL, after_json TEXT NOT NULL,
    created_by VARCHAR(100) NOT NULL, created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_event_charge FOREIGN KEY(charge_id, establishment_id, student_id) REFERENCES student_fee_charges(id, establishment_id, student_id)
);
CREATE INDEX idx_financial_events_charge ON tuition_financial_events(charge_id, created_at);
CREATE TABLE tuition_financial_operations (
    id UUID PRIMARY KEY, establishment_id UUID NOT NULL, student_id UUID NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL, request_hash VARCHAR(64) NOT NULL, response_json TEXT NOT NULL,
    kind VARCHAR(40) NOT NULL, created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_financial_operation_key UNIQUE(establishment_id, idempotency_key),
    CONSTRAINT fk_operation_student FOREIGN KEY(student_id, establishment_id) REFERENCES students(id, establishment_id)
);
CREATE TABLE tuition_credit_entries (
    id UUID PRIMARY KEY, establishment_id UUID NOT NULL, student_id UUID NOT NULL, currency VARCHAR(3) NOT NULL,
    amount NUMERIC(12,2) NOT NULL, kind VARCHAR(16) NOT NULL, receipt_number VARCHAR(32) NOT NULL,
    reason VARCHAR(1000) NOT NULL, created_by VARCHAR(100) NOT NULL, created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_credit_student FOREIGN KEY(student_id, establishment_id) REFERENCES students(id, establishment_id),
    CONSTRAINT ck_credit_amount CHECK(amount <> 0),
    CONSTRAINT ck_credit_kind CHECK(kind IN ('DEPOSIT', 'APPLY', 'REFUND'))
);
CREATE TABLE tuition_reminder_settings (
    establishment_id UUID PRIMARY KEY REFERENCES establishments(id), enabled BOOLEAN NOT NULL,
    days_before INTEGER NOT NULL CHECK(days_before BETWEEN 0 AND 90), repeat_days INTEGER NOT NULL CHECK(repeat_days BETWEEN 1 AND 365),
    zone_id VARCHAR(60) NOT NULL, updated_by VARCHAR(100) NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE TABLE tuition_payment_notifications (
    id UUID PRIMARY KEY, installment_id UUID NOT NULL, establishment_id UUID NOT NULL, student_id UUID NOT NULL,
    kind VARCHAR(16) NOT NULL, notification_date DATE NOT NULL, message VARCHAR(1000) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_installment_notification UNIQUE(installment_id, kind, notification_date),
    CONSTRAINT fk_notification_installment FOREIGN KEY(installment_id, establishment_id, student_id) REFERENCES student_payment_installments(id, establishment_id, student_id)
);

-- Preserve the exact historic amount, due date, payment and receipt. No new debt is created.
INSERT INTO student_payment_schedules(charge_id, establishment_id, student_id, academic_year_id, enrollment_id,
    legacy, gross_amount, discount_amount, minimum_at_enrollment, lifecycle, created_at, created_by)
SELECT c.id, c.establishment_id, c.student_id, c.academic_year_id, e.id, TRUE, c.amount, 0, c.amount, 'ACTIVE', c.created_at, 'migration-v23'
FROM student_fee_charges c LEFT JOIN enrollments e ON e.establishment_id=c.establishment_id AND e.student_id=c.student_id AND e.academic_year_id=c.academic_year_id;
INSERT INTO student_payment_installments(id, charge_id, establishment_id, student_id, installment_order, label,
    original_amount, amount, due_on, grace_ends_on, required_at_enrollment, is_deposit, lifecycle, created_at)
SELECT c.id, c.id, c.establishment_id, c.student_id, 0, c.name, c.amount, c.amount, c.due_date, c.due_date, TRUE, FALSE, 'ACTIVE', c.created_at
FROM student_fee_charges c;
INSERT INTO tuition_payment_allocations(id, payment_id, installment_id, charge_id, establishment_id, student_id, amount, created_at)
SELECT p.id, p.id, p.charge_id, p.charge_id, p.establishment_id, p.student_id, p.amount, p.received_at FROM tuition_payments p;

INSERT INTO security_permissions(id, code, description) VALUES
('d1057c1d-7dc7-478f-9500-000000000001', 'can_payment_plan_read', 'Read payment plans'),
('d1057c1d-7dc7-478f-9500-000000000002', 'can_payment_plan_create', 'Create immutable payment plan versions'),
('d1057c1d-7dc7-478f-9500-000000000003', 'can_payment_plan_delete', 'Disable payment plans'),
('d1057c1d-7dc7-478f-9500-000000000004', 'can_payment_schedule_read', 'Read payment schedules and previews'),
('d1057c1d-7dc7-478f-9500-000000000005', 'can_payment_schedule_override', 'Approve individual financial exceptions'),
('d1057c1d-7dc7-478f-9500-000000000006', 'can_payment_schedule_update', 'Defer and reschedule balances'),
('d1057c1d-7dc7-478f-9500-000000000007', 'can_payment_allocate', 'Allocate payments manually'),
('d1057c1d-7dc7-478f-9500-000000000008', 'can_payment_refund', 'Refund or void payments'),
('d1057c1d-7dc7-478f-9500-000000000009', 'can_payment_reminder_update', 'Configure payment reminders'),
('d1057c1d-7dc7-478f-9500-000000000010', 'can_enrollment_cancel', 'Cancel an enrollment while preserving financial history');
INSERT INTO security_role_permissions(role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.code = 'ESTABLISHMENT_ADMIN' AND p.code IN ('can_payment_plan_read','can_payment_plan_create','can_payment_plan_delete',
'can_payment_schedule_read','can_payment_schedule_override','can_payment_schedule_update','can_payment_allocate','can_payment_refund','can_payment_reminder_update','can_enrollment_cancel');
