-- Un modèle peut viser plusieurs classes et/ou des élèves précis. Aucune ligne : aucune restriction.
CREATE TABLE tuition_payment_plan_classes (
    plan_id UUID NOT NULL, establishment_id UUID NOT NULL, school_class_id UUID NOT NULL,
    CONSTRAINT pk_payment_plan_class PRIMARY KEY (plan_id, school_class_id),
    CONSTRAINT fk_plan_class_plan FOREIGN KEY (plan_id, establishment_id) REFERENCES tuition_payment_plans (id, establishment_id),
    CONSTRAINT fk_plan_class_class FOREIGN KEY (school_class_id, establishment_id) REFERENCES school_classes (id, establishment_id)
);
CREATE TABLE tuition_payment_plan_students (
    plan_id UUID NOT NULL, establishment_id UUID NOT NULL, student_id UUID NOT NULL,
    CONSTRAINT pk_payment_plan_student PRIMARY KEY (plan_id, student_id),
    CONSTRAINT fk_plan_student_plan FOREIGN KEY (plan_id, establishment_id) REFERENCES tuition_payment_plans (id, establishment_id),
    CONSTRAINT fk_plan_student_student FOREIGN KEY (student_id, establishment_id) REFERENCES students (id, establishment_id)
);
-- school_class_id reste en place pour l'historique ; la portée est désormais lue dans la table dédiée.
INSERT INTO tuition_payment_plan_classes (plan_id, establishment_id, school_class_id)
SELECT id, establishment_id, school_class_id FROM tuition_payment_plans WHERE school_class_id IS NOT NULL;

-- Précision des frais de type « Autres » (tenues, APE…). Les frais existants restent sans description.
ALTER TABLE tuition_fee_definitions ADD COLUMN description VARCHAR(500);

-- Deux élèves peuvent avoir un frais individuel de même nom ; les frais communs restent uniques par année.
ALTER TABLE tuition_fee_definitions DROP CONSTRAINT uq_tuition_fee_year_name;
ALTER TABLE tuition_fee_definitions ADD CONSTRAINT uq_tuition_fee_year_name
    UNIQUE NULLS NOT DISTINCT (establishment_id, academic_year_id, name, student_id);
