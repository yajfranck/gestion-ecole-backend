-- Rôle modèle « Enseignant », à attribuer par le poste. Une école qui aurait déjà créé son propre rôle TEACHER garde le sien.
INSERT INTO security_roles (id, code, name, description, enabled)
SELECT 'b2d7c1f4-42a0-4c1e-8b20-000000000001', 'TEACHER', 'Enseignant',
    'Classes, élèves, présences, cours, devoirs et séances à distance', TRUE
WHERE NOT EXISTS (SELECT 1 FROM security_roles WHERE code = 'TEACHER');

-- Ni finances, ni notes de santé, ni messagerie partagée avec les parents, ni gestion du personnel.
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.id = 'b2d7c1f4-42a0-4c1e-8b20-000000000001'
    AND p.code IN ('can_establishment_read', 'can_employee_read_self', 'can_communication_read_self', 'can_user_change_password',
        'can_academic_year_read', 'can_academic_period_read', 'can_timetable_read',
        'can_school_class_read', 'can_subject_read', 'can_class_subject_read', 'can_student_read', 'can_enrollment_read',
        'can_attendance_read', 'can_attendance_write',
        'can_learning_content_read', 'can_learning_content_create', 'can_learning_content_update',
        'can_learning_content_publish', 'can_learning_content_archive',
        'can_remote_session_read', 'can_remote_session_create', 'can_remote_session_update',
        'can_remote_session_cancel', 'can_remote_session_attendance_write');

-- Sans lecture de l'année, un membre du personnel ne pouvait ouvrir ni l'année en cours ni son calendrier.
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.code = 'STAFF' AND r.establishment_id IS NULL
    AND p.code IN ('can_academic_year_read', 'can_academic_period_read')
    AND NOT EXISTS (SELECT 1 FROM security_role_permissions held WHERE held.role_id = r.id AND held.permission_id = p.id);

-- Libellés affichés dans l'application, sauf s'ils ont été personnalisés.
UPDATE security_roles SET name = 'Personnel', description = 'Accès commun à tout le personnel : profil, annonces reçues et calendrier'
WHERE code = 'STAFF' AND establishment_id IS NULL AND name = 'Staff member';
UPDATE security_roles SET name = 'Administrateur établissement', description = 'Gère un établissement et son personnel'
WHERE code = 'ESTABLISHMENT_ADMIN' AND establishment_id IS NULL AND name = 'Establishment administrator';
UPDATE security_roles SET description = 'Parent ou tuteur : suivi de ses propres enfants'
WHERE code = 'PARENT' AND establishment_id IS NULL AND description = 'Parent or legal guardian';
