-- Index des lectures de soldes. Une clé étrangère n'en crée pas sous PostgreSQL, et les contraintes uniques existantes commencent par id.
CREATE INDEX idx_installments_charge ON student_payment_installments (charge_id);
CREATE INDEX idx_allocations_charge ON tuition_payment_allocations (charge_id);
CREATE INDEX idx_allocations_payment ON tuition_payment_allocations (payment_id);
CREATE INDEX idx_allocation_reversals_allocation ON tuition_allocation_reversals (allocation_id);
CREATE INDEX idx_payment_reversals_charge ON tuition_payment_reversals (charge_id);
CREATE INDEX idx_payment_reversals_payment ON tuition_payment_reversals (payment_id);
CREATE INDEX idx_payment_reversals_student ON tuition_payment_reversals (student_id, created_at);
CREATE INDEX idx_credit_entries_student ON tuition_credit_entries (student_id, created_at);
-- Rappels lus par le portail des parents.
CREATE INDEX idx_payment_notifications_student ON tuition_payment_notifications (student_id, created_at);
-- Élèves d'une classe pour une année.
CREATE INDEX idx_enrollments_class_year ON enrollments (school_class_id, academic_year_id);
