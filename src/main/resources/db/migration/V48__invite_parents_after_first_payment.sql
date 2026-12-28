-- Une demande acceptée attend le règlement du premier frais requis avant l'invitation du parent.
ALTER TABLE admission_requests DROP CONSTRAINT ck_admission_requests_status;
ALTER TABLE admission_requests ADD CONSTRAINT ck_admission_requests_status CHECK (status IN
    ('DRAFT', 'SUBMITTED', 'CHANGES_REQUESTED', 'REJECTED', 'AWAITING_PAYMENT', 'INVITED', 'JOINED', 'WITHDRAWN'));
CREATE INDEX idx_admission_requests_student ON admission_requests (student_id);
