-- Rôle modèle « Caissier », à attribuer par le poste. Une école qui aurait déjà créé son propre rôle CASHIER garde le sien.
INSERT INTO security_roles (id, code, name, description, enabled)
SELECT 'b2d7c1f4-52a0-4c1e-8b20-000000000001', 'CASHIER', 'Caissier',
    'Encaissement des frais scolaires, reçus, soldes et historique des paiements', TRUE
WHERE NOT EXISTS (SELECT 1 FROM security_roles WHERE code = 'CASHIER');

-- Ni dérogation, ni remise, ni remboursement, ni configuration des frais : ces décisions restent à la direction.
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.id = 'b2d7c1f4-52a0-4c1e-8b20-000000000001'
    AND p.code IN ('can_establishment_read', 'can_employee_read_self', 'can_communication_read_self', 'can_user_change_password',
        'can_academic_year_read', 'can_academic_period_read',
        'can_school_class_read', 'can_student_read', 'can_enrollment_read',
        'can_tuition_fee_type_read', 'can_tuition_read', 'can_tuition_outstanding_read', 'can_payment_schedule_read',
        'can_payment_record', 'can_payment_receipt_read');
