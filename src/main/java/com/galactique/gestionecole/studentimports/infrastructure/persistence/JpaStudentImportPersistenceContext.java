package com.galactique.gestionecole.studentimports.infrastructure.persistence;

import org.springframework.stereotype.Component;

import com.galactique.gestionecole.studentimports.application.StudentImportPersistenceContext;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Component
class JpaStudentImportPersistenceContext implements StudentImportPersistenceContext {
	@PersistenceContext
	private EntityManager entityManager;

	@Override
	public void flushAndClear() {
		entityManager.flush();
		entityManager.clear();
	}
}
