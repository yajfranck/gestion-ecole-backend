-- Un élève importé peut être inscrit dans sa classe avant que les salles existent ; la salle est affectée ensuite.
ALTER TABLE enrollments ALTER COLUMN classroom_id DROP NOT NULL;

ALTER TABLE student_imports ADD COLUMN without_classroom_count INTEGER NOT NULL DEFAULT 0;
