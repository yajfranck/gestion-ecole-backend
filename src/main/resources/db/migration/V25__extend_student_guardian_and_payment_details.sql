ALTER TABLE students ADD COLUMN health_notes VARCHAR(4000);
ALTER TABLE guardian_student_links ADD COLUMN phone VARCHAR(40);
ALTER TABLE guardian_student_links ADD COLUMN postal_address VARCHAR(254);
ALTER TABLE guardian_student_links ADD COLUMN relationship VARCHAR(16);
ALTER TABLE guardian_student_links ADD CONSTRAINT ck_guardian_relationship CHECK(relationship IS NULL OR relationship IN ('FATHER','MOTHER','UNCLE','AUNT','SIBLING','OTHER'));
ALTER TABLE tuition_payments ADD COLUMN description VARCHAR(500);
INSERT INTO school_payment_methods(id,establishment_id,code,name,enabled)
SELECT gen_random_uuid(),e.id,'OTHER','AUTRE',true FROM establishments e
WHERE NOT EXISTS(SELECT 1 FROM school_payment_methods m WHERE m.establishment_id=e.id AND m.code='OTHER');
INSERT INTO security_permissions(id,code,description) VALUES
('d1057c1d-7dc7-478f-9500-000000000025','can_guardian_update','Update student-specific guardian contact and relationship'),
('d1057c1d-7dc7-478f-9500-000000000026','can_student_report_read','Read and export student financial reports');
INSERT INTO security_role_permissions(role_id,permission_id)
SELECT r.id,p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE r.code='ESTABLISHMENT_ADMIN' AND p.code IN ('can_guardian_update','can_student_report_read');
