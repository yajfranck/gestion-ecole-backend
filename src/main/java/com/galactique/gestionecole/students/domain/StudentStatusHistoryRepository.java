package com.galactique.gestionecole.students.domain;

import java.util.List;
import java.util.UUID;

public interface StudentStatusHistoryRepository {
	void add(StudentStatusChange change);

	/** Changements du plus récent au plus ancien. */
	List<StudentStatusChange> findAll(UUID establishmentId, UUID studentId);
}
