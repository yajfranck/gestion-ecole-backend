-- Type de frais suivi pour une session d'examen ; NULL conserve le type système « Frais d'examen ».
ALTER TABLE exam_sessions ADD COLUMN fee_type_id UUID;
ALTER TABLE exam_sessions ADD CONSTRAINT fk_exam_session_fee_type FOREIGN KEY (fee_type_id, establishment_id)
    REFERENCES tuition_fee_types(id, establishment_id);
CREATE INDEX idx_exam_session_fee_type ON exam_sessions(fee_type_id);
