package com.galactique.gestionecole.studentimports.application;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.schoolclasses.application.SchoolCalendarApplicationService;
import com.galactique.gestionecole.studentimports.domain.StudentImport;
import com.galactique.gestionecole.studentimports.domain.StudentImportFailure;
import com.galactique.gestionecole.studentimports.domain.StudentImportRepository;

@Service
public class StudentImportService {
	private final StudentImportRepository imports;
	private final StudentImportProcessor processor;
	private final SchoolCalendarApplicationService calendar;
	private final LicenseApplicationService licenses;
	private final TaskExecutor executor;
	private final Clock clock;

	public StudentImportService(StudentImportRepository imports, StudentImportProcessor processor,
		SchoolCalendarApplicationService calendar, LicenseApplicationService licenses,
		@Qualifier("applicationTaskExecutor") TaskExecutor executor, Clock clock) {
		this.imports = imports;
		this.processor = processor;
		this.calendar = calendar;
		this.licenses = licenses;
		this.executor = executor;
		this.clock = clock;
	}

	/**
	 * Vérifie l’accès et la structure du fichier, puis confie les lignes à une tâche de fond. Volontairement hors
	 * transaction : le suivi doit être validé en base avant que la tâche ne le mette à jour.
	 */
	public StudentImport submit(UUID establishmentId, UUID academicYearId, byte[] content,
		String deferralApprovalReason, EmployeeActor actor) {
		requireAccess(establishmentId, academicYearId, actor);
		List<StudentImportRow> rows = StudentImportFileReader.read(content);
		StudentImport studentImport = imports.create(establishmentId, academicYearId, rows.size(), actor.username(),
			clock.instant());
		try {
			executor.execute(() -> processor.process(studentImport, rows, deferralApprovalReason, actor));
		} catch (TaskRejectedException exception) {
			imports.markFailed(studentImport.id(), StudentImportFailure.INTERRUPTED, List.of(), clock.instant());
			throw exception;
		}
		return studentImport;
	}

	public StudentImport find(UUID establishmentId, UUID academicYearId, UUID importId, EmployeeActor actor) {
		requireAccess(establishmentId, academicYearId, actor);
		return imports.find(establishmentId, academicYearId, importId).orElseThrow(StudentImportNotFoundException::new);
	}

	private void requireAccess(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		if (!licenses.canAccessFeature(establishmentId, LicenseFeature.STUDENT_RECORDS, clock.instant())) {
			throw new StudentImportAccessDeniedException();
		}
		calendar.findYear(establishmentId, academicYearId, actor);
	}
}
