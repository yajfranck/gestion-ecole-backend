package com.galactique.gestionecole.studentimports.application;

import java.time.Clock;
import java.util.Collection;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.enrollments.application.EnrollmentAccessDeniedException;
import com.galactique.gestionecole.enrollments.application.EnrollmentNotFoundException;
import com.galactique.gestionecole.guardians.application.GuardianAccessDeniedException;
import com.galactique.gestionecole.guardians.application.GuardianInvitationMailer;
import com.galactique.gestionecole.guardians.application.PendingGuardianInvitation;
import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarAccessDeniedException;
import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarNotFoundException;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogAccessDeniedException;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogNotFoundException;
import com.galactique.gestionecole.studentimports.domain.StudentImport;
import com.galactique.gestionecole.studentimports.domain.StudentImportError;
import com.galactique.gestionecole.studentimports.domain.StudentImportFailure;
import com.galactique.gestionecole.studentimports.domain.StudentImportRepository;
import com.galactique.gestionecole.students.application.StudentAccessDeniedException;
import com.galactique.gestionecole.students.application.StudentNotFoundException;
import com.galactique.gestionecole.subscriptions.application.SubscriptionQuotaExceededException;

/** Exécute un import hors requête HTTP. Aucune exception ne sort : l’issue est toujours enregistrée. */
@Component
class StudentImportProcessor {
	private static final Logger logger = LoggerFactory.getLogger(StudentImportProcessor.class);

	private final StudentImportWriter writer;
	private final StudentImportRepository imports;
	private final GuardianInvitationMailer invitationMailer;
	private final Clock clock;

	StudentImportProcessor(StudentImportWriter writer, StudentImportRepository imports,
		GuardianInvitationMailer invitationMailer, Clock clock) {
		this.writer = writer;
		this.imports = imports;
		this.invitationMailer = invitationMailer;
		this.clock = clock;
	}

	void process(StudentImport studentImport, List<StudentImportRow> rows, String deferralApprovalReason,
		EmployeeActor actor) {
		Collection<PendingGuardianInvitation> invitations;
		try {
			imports.markProcessing(studentImport.id(), clock.instant());
			invitations = writer.write(studentImport, rows, deferralApprovalReason, actor);
		} catch (InvalidStudentImportRowsException exception) {
			fail(studentImport, StudentImportFailure.INVALID_ROWS, exception.errors());
			return;
		} catch (SubscriptionQuotaExceededException exception) {
			fail(studentImport, StudentImportFailure.QUOTA_EXCEEDED, List.of());
			return;
		} catch (AcademicCalendarAccessDeniedException | AcademicCalendarNotFoundException
			| SchoolCatalogAccessDeniedException | SchoolCatalogNotFoundException | StudentAccessDeniedException
			| StudentNotFoundException | EnrollmentAccessDeniedException | EnrollmentNotFoundException
			| GuardianAccessDeniedException exception) {
			fail(studentImport, StudentImportFailure.ACCESS_DENIED, List.of());
			return;
		} catch (RuntimeException exception) {
			// Le message d’une erreur SQL peut citer des données d’élèves : seul son type est journalisé.
			logger.error("Échec inattendu de l’import d’élèves importId={} cause={}", studentImport.id(),
				exception.getClass().getName());
			fail(studentImport, StudentImportFailure.INTERNAL_ERROR, List.of());
			return;
		}
		sendInvitations(studentImport, invitations);
	}

	private void fail(StudentImport studentImport, StudentImportFailure failure, List<StudentImportError> errors) {
		imports.markFailed(studentImport.id(), failure, errors, clock.instant());
	}

	/** Les élèves sont déjà enregistrés : un e-mail refusé est compté sans remettre l’import en cause. */
	private void sendInvitations(StudentImport studentImport, Collection<PendingGuardianInvitation> invitations) {
		int failures = 0;
		for (PendingGuardianInvitation invitation : invitations) {
			try {
				invitationMailer.sendInvitation(invitation.guardian(), invitation.token(), invitation.establishmentName());
			} catch (RuntimeException exception) {
				failures++;
				logger.warn("Invitation non envoyée importId={} guardianId={} cause={}", studentImport.id(),
					invitation.guardian().id(), exception.getClass().getName());
			}
		}
		if (failures > 0) {
			imports.recordFailedInvitations(studentImport.id(), failures);
		}
	}
}
