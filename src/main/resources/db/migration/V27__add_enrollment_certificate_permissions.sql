INSERT INTO security_permissions(id,code,description) VALUES
('d1057c1d-7dc7-478f-9500-000000000028','can_enrollment_certificate_read','Generate a student enrollment certificate as PDF'),
('d1057c1d-7dc7-478f-9500-000000000029','can_enrollment_certificate_send','Email a student enrollment certificate to linked guardians');
INSERT INTO security_role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.code='ESTABLISHMENT_ADMIN' AND p.code IN ('can_enrollment_certificate_read','can_enrollment_certificate_send');
