-- Barème de l'année. Sans ligne, l'application utilise 20 et une moyenne de passage de 10, modifiables par l'école.
CREATE TABLE grading_settings (
    academic_year_id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    scale NUMERIC(5, 2) NOT NULL,
    passing_average NUMERIC(5, 2) NOT NULL,
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_grading_settings_year FOREIGN KEY (academic_year_id, establishment_id) REFERENCES academic_years(id, establishment_id),
    CONSTRAINT ck_grading_settings CHECK (scale > 0 AND passing_average >= 0 AND passing_average <= scale)
);
CREATE TABLE grading_mentions (
    academic_year_id UUID NOT NULL,
    minimum NUMERIC(5, 2) NOT NULL,
    label VARCHAR(60) NOT NULL,
    CONSTRAINT pk_grading_mention PRIMARY KEY (academic_year_id, minimum),
    CONSTRAINT fk_grading_mention_settings FOREIGN KEY (academic_year_id) REFERENCES grading_settings(academic_year_id)
);
-- Trimestre : regroupe des périodes du calendrier (les séquences), chacune dans un seul trimestre.
CREATE TABLE grading_terms (
    id UUID PRIMARY KEY,
    academic_year_id UUID NOT NULL,
    name VARCHAR(100) NOT NULL,
    sort_order INTEGER NOT NULL,
    CONSTRAINT fk_grading_term_year FOREIGN KEY (academic_year_id) REFERENCES academic_years(id)
);
CREATE TABLE grading_term_periods (
    period_id UUID PRIMARY KEY,
    term_id UUID NOT NULL,
    weight NUMERIC(5, 2) NOT NULL,
    CONSTRAINT fk_term_period_term FOREIGN KEY (term_id) REFERENCES grading_terms(id),
    CONSTRAINT fk_term_period_period FOREIGN KEY (period_id) REFERENCES academic_periods(id),
    CONSTRAINT ck_term_period_weight CHECK (weight > 0)
);
CREATE INDEX idx_term_period_term ON grading_term_periods(term_id);
CREATE TABLE subject_coefficients (
    academic_year_id UUID NOT NULL,
    school_class_id UUID NOT NULL,
    subject_id UUID NOT NULL,
    coefficient NUMERIC(5, 2) NOT NULL,
    CONSTRAINT pk_subject_coefficient PRIMARY KEY (academic_year_id, school_class_id, subject_id),
    CONSTRAINT fk_subject_coefficient_year FOREIGN KEY (academic_year_id) REFERENCES academic_years(id),
    CONSTRAINT fk_subject_coefficient_subject FOREIGN KEY (school_class_id, subject_id)
        REFERENCES school_class_subjects(school_class_id, subject_id),
    CONSTRAINT ck_subject_coefficient CHECK (coefficient > 0)
);

CREATE TABLE assessments (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    academic_year_id UUID NOT NULL,
    classroom_id UUID NOT NULL,
    subject_id UUID NOT NULL,
    period_id UUID NOT NULL,
    title VARCHAR(120) NOT NULL,
    assessed_on DATE NOT NULL,
    max_score NUMERIC(6, 2) NOT NULL,
    weight NUMERIC(5, 2) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_by VARCHAR(254) NOT NULL,
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_assessment_year FOREIGN KEY (academic_year_id, establishment_id) REFERENCES academic_years(id, establishment_id),
    CONSTRAINT fk_assessment_classroom FOREIGN KEY (classroom_id) REFERENCES classrooms(id),
    CONSTRAINT fk_assessment_subject FOREIGN KEY (subject_id) REFERENCES subjects(id),
    CONSTRAINT fk_assessment_period FOREIGN KEY (period_id) REFERENCES academic_periods(id),
    CONSTRAINT ck_assessment CHECK (max_score > 0 AND weight > 0)
);
CREATE INDEX idx_assessment_list ON assessments(classroom_id, period_id, subject_id);
-- Une note null avec absent = TRUE ne compte pas dans la moyenne ; un zéro doit être saisi.
CREATE TABLE assessment_scores (
    assessment_id UUID NOT NULL,
    student_id UUID NOT NULL,
    score NUMERIC(6, 2),
    absent BOOLEAN NOT NULL DEFAULT FALSE,
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_assessment_score PRIMARY KEY (assessment_id, student_id),
    CONSTRAINT fk_assessment_score FOREIGN KEY (assessment_id) REFERENCES assessments(id),
    CONSTRAINT fk_assessment_score_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT ck_assessment_score CHECK (score IS NULL AND absent OR score >= 0 AND NOT absent)
);
CREATE INDEX idx_assessment_score_student ON assessment_scores(student_id);

-- Le bulletin porte sur une période ou un trimestre (scope_id). Conseil de classe saisi avant publication.
CREATE TABLE class_council_entries (
    scope_id UUID NOT NULL,
    student_id UUID NOT NULL,
    classroom_id UUID NOT NULL,
    appreciation VARCHAR(500),
    decision VARCHAR(100),
    updated_by VARCHAR(254) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_class_council PRIMARY KEY (scope_id, student_id),
    CONSTRAINT fk_class_council_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_class_council_classroom FOREIGN KEY (classroom_id) REFERENCES classrooms(id)
);
-- Contenu figé à la publication : un changement ultérieur de coefficient ne réécrit pas un bulletin remis.
CREATE TABLE report_cards (
    id UUID PRIMARY KEY,
    establishment_id UUID NOT NULL,
    academic_year_id UUID NOT NULL,
    classroom_id UUID NOT NULL,
    student_id UUID NOT NULL,
    scope_id UUID NOT NULL,
    scope_name VARCHAR(100) NOT NULL,
    average NUMERIC(6, 2),
    rank_position INTEGER,
    ranked_count INTEGER NOT NULL,
    scale NUMERIC(5, 2) NOT NULL,
    content TEXT NOT NULL,
    published BOOLEAN NOT NULL,
    published_by VARCHAR(254) NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_report_card UNIQUE (student_id, scope_id),
    CONSTRAINT fk_report_card_year FOREIGN KEY (academic_year_id, establishment_id) REFERENCES academic_years(id, establishment_id),
    CONSTRAINT fk_report_card_classroom FOREIGN KEY (classroom_id) REFERENCES classrooms(id),
    CONSTRAINT fk_report_card_student FOREIGN KEY (student_id) REFERENCES students(id)
);
CREATE INDEX idx_report_card_classroom ON report_cards(classroom_id, scope_id);

INSERT INTO security_permissions (id, code, description) VALUES
    ('f59a1b7e-3c42-4d0a-9e11-000000000001', 'can_grade_read', 'Read assessments, results and report cards'),
    ('f59a1b7e-3c42-4d0a-9e11-000000000002', 'can_grade_write', 'Record assessments and scores of own subjects'),
    ('f59a1b7e-3c42-4d0a-9e11-000000000003', 'can_grade_configure', 'Configure scale, mentions, terms and coefficients'),
    ('f59a1b7e-3c42-4d0a-9e11-000000000004', 'can_grade_publish', 'Record class council, publish report cards and correct any score');
INSERT INTO security_role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM security_roles r CROSS JOIN security_permissions p
WHERE (r.establishment_id IS NULL AND r.code = 'ESTABLISHMENT_ADMIN'
        AND p.code IN ('can_grade_read', 'can_grade_write', 'can_grade_configure', 'can_grade_publish'))
    OR (r.id = 'b2d7c1f4-42a0-4c1e-8b20-000000000001' AND p.code IN ('can_grade_read', 'can_grade_write'));
