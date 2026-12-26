ALTER TABLE attendance_records DROP CONSTRAINT ck_attendance_status;
ALTER TABLE attendance_records ADD CONSTRAINT ck_attendance_status CHECK (status IN ('PRESENT', 'ABSENT', 'LATE'));

INSERT INTO security_permissions(id,code,description) VALUES
('d1057c1d-7dc7-478f-9500-000000000031','can_student_health_read','Read confidential student health notes');

-- Les rôles qui modifient déjà la fiche élève gardent l'accès aux notes de santé ; les simples lecteurs le perdent.
INSERT INTO security_role_permissions(role_id,permission_id)
SELECT rp.role_id, health.id
FROM security_role_permissions rp
JOIN security_permissions p ON p.id = rp.permission_id AND p.code = 'can_student_update'
CROSS JOIN security_permissions health
WHERE health.code = 'can_student_health_read';
