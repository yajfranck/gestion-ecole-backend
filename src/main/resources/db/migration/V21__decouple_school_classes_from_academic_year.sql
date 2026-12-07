-- Une classe devient un niveau permanent de l'établissement (« Sixième ») au lieu d'une entité
-- recréée chaque année. La salle (« Sixième A ») reste l'instance annuelle : elle porte déjà
-- academic_year_id, la capacité et les inscriptions, et ne change donc pas de nature.
--
-- Les classes de même code présentes sur plusieurs années sont fusionnées en une seule ligne.
-- La ligne conservée est la plus ancienne ; aucune classe n'est inventée ni supprimée sans
-- report de ses rattachements.

-- 1. Table de correspondance ancienne classe -> classe conservée, par établissement et code.
CREATE TABLE tmp_school_class_merge AS
SELECT sc.id AS old_id,
       (SELECT k.id FROM school_classes k
         WHERE k.establishment_id = sc.establishment_id AND k.code = sc.code
         ORDER BY k.created_at, k.id
         LIMIT 1) AS kept_id
FROM school_classes sc;

-- 2. Une salle doit rester unique par année : sans cela, deux salles « A » de deux années
--    distinctes entreraient en collision une fois leurs classes fusionnées.
ALTER TABLE classrooms DROP CONSTRAINT uq_classrooms_class_code;

-- 3. Report des rattachements vers la classe conservée.
UPDATE classrooms SET school_class_id =
    (SELECT kept_id FROM tmp_school_class_merge m WHERE m.old_id = school_class_id);
UPDATE enrollments SET school_class_id =
    (SELECT kept_id FROM tmp_school_class_merge m WHERE m.old_id = school_class_id);
UPDATE learning_contents SET school_class_id =
    (SELECT kept_id FROM tmp_school_class_merge m WHERE m.old_id = school_class_id);
UPDATE tuition_fee_definitions SET school_class_id =
    (SELECT kept_id FROM tmp_school_class_merge m WHERE m.old_id = school_class_id)
    WHERE school_class_id IS NOT NULL;
UPDATE tuition_fee_classes SET school_class_id =
    (SELECT kept_id FROM tmp_school_class_merge m WHERE m.old_id = school_class_id);
UPDATE classroom_subject_teachers SET school_class_id =
    (SELECT kept_id FROM tmp_school_class_merge m WHERE m.old_id = school_class_id);
UPDATE timetable_entries SET school_class_id =
    (SELECT kept_id FROM tmp_school_class_merge m WHERE m.old_id = school_class_id);

-- 4. Les affectations de matières sont dédupliquées : la même matière sur « Sixième » de deux
--    années donne une seule affectation. La plus ancienne est conservée avec son identifiant,
--    ce qui préserve les références de classroom_subject_teachers et timetable_entries.
UPDATE school_class_subjects SET school_class_id =
    (SELECT kept_id FROM tmp_school_class_merge m WHERE m.old_id = school_class_id);
DELETE FROM school_class_subjects WHERE id NOT IN (
    SELECT keep_id FROM (
        SELECT (SELECT k.id FROM school_class_subjects k
                 WHERE k.school_class_id = s.school_class_id AND k.subject_id = s.subject_id
                 ORDER BY k.created_at, k.id
                 LIMIT 1) AS keep_id
        FROM school_class_subjects s) AS kept);

-- 5. Les liens de reprise d'année portaient la provenance des classes copiées. La classe n'étant
--    plus annuelle, ces liens n'ont plus d'objet ; les salles reprises gardent les leurs.
DROP TABLE school_year_rollover_classes;

-- 6. Suppression des classes fusionnées, désormais sans rattachement.
DELETE FROM school_classes WHERE id NOT IN (SELECT kept_id FROM tmp_school_class_merge);

-- 7. Les clés étrangères composites incluant l'année sont refaites sans elle.
ALTER TABLE classrooms DROP CONSTRAINT fk_classrooms_class_scope;
ALTER TABLE enrollments DROP CONSTRAINT fk_enrollments_class_year_establishment;
ALTER TABLE learning_contents DROP CONSTRAINT fk_learning_content_class;
ALTER TABLE tuition_fee_definitions DROP CONSTRAINT fk_tuition_fee_class_scope;
ALTER TABLE tuition_fee_classes DROP CONSTRAINT fk_tuition_fee_classes_class;

DROP INDEX idx_school_classes_year_enabled_name;
ALTER TABLE school_classes DROP CONSTRAINT uq_school_classes_year_code;
ALTER TABLE school_classes DROP CONSTRAINT uq_school_classes_id_establishment_year;
ALTER TABLE school_classes DROP CONSTRAINT uq_school_classes_id_year_establishment;
ALTER TABLE school_classes DROP CONSTRAINT fk_school_classes_year_establishment;
ALTER TABLE school_classes DROP COLUMN academic_year_id;
ALTER TABLE school_classes
    ADD CONSTRAINT uq_school_classes_establishment_code UNIQUE (establishment_id, code);
CREATE INDEX idx_school_classes_establishment_enabled_name
    ON school_classes (establishment_id, enabled, name);

-- 8. La salle garantit désormais elle-même l'appartenance à son année et à sa classe.
ALTER TABLE classrooms
    ADD CONSTRAINT uq_classrooms_class_year_code UNIQUE (school_class_id, academic_year_id, code);
ALTER TABLE classrooms ADD CONSTRAINT fk_classrooms_class_establishment
    FOREIGN KEY (school_class_id, establishment_id) REFERENCES school_classes (id, establishment_id);
ALTER TABLE classrooms ADD CONSTRAINT fk_classrooms_year_establishment
    FOREIGN KEY (academic_year_id, establishment_id) REFERENCES academic_years (id, establishment_id);

ALTER TABLE enrollments ADD CONSTRAINT fk_enrollments_class_establishment
    FOREIGN KEY (school_class_id, establishment_id) REFERENCES school_classes (id, establishment_id);
ALTER TABLE learning_contents ADD CONSTRAINT fk_learning_content_class
    FOREIGN KEY (school_class_id, establishment_id) REFERENCES school_classes (id, establishment_id);
ALTER TABLE tuition_fee_definitions ADD CONSTRAINT fk_tuition_fee_class_scope
    FOREIGN KEY (school_class_id, establishment_id) REFERENCES school_classes (id, establishment_id);
ALTER TABLE tuition_fee_classes ADD CONSTRAINT fk_tuition_fee_classes_class
    FOREIGN KEY (school_class_id, establishment_id) REFERENCES school_classes (id, establishment_id);

DROP TABLE tmp_school_class_merge;
