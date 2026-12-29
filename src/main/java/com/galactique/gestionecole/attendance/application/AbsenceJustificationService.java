package com.galactique.gestionecole.attendance.application;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.attendance.application.AbsenceJustificationConflictException.Reason;
import com.galactique.gestionecole.attendance.domain.AbsenceJustification;
import com.galactique.gestionecole.attendance.domain.AbsenceJustificationRepository;
import com.galactique.gestionecole.attendance.domain.AbsenceJustificationStatus;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarAccessDeniedException;
import com.galactique.gestionecole.schoolclasses.application.AcademicCalendarNotFoundException;
import com.galactique.gestionecole.schoolclasses.application.SchoolCalendarApplicationService;
import com.galactique.gestionecole.shared.ResultPage;
import com.galactique.gestionecole.shared.files.PrivateDocumentStorage;
import com.galactique.gestionecole.shared.files.PrivateDocumentStorage.Folder;

/** Les méthodes suffixées {@code ForGuardian} supposent le lien tuteur/enfant et l'inscription déjà contrôlés. */
@Service
public class AbsenceJustificationService {
	private static final int MAX_DAYS = 90;
	private static final int MAX_REASON = 1000;
	private static final int MAX_COMMENT = 500;

	public record File(byte[] bytes, String name, String mediaType) { }

	public record Download(AbsenceJustification.Document document, InputStream stream) { }

	private final AbsenceJustificationRepository justifications;
	private final SchoolCalendarApplicationService calendar;
	private final LicenseApplicationService licenses;
	private final PrivateDocumentStorage documents;

	public AbsenceJustificationService(AbsenceJustificationRepository justifications, SchoolCalendarApplicationService calendar,
		LicenseApplicationService licenses, PrivateDocumentStorage documents) {
		this.justifications = justifications;
		this.calendar = calendar;
		this.licenses = licenses;
		this.documents = documents;
	}

	@Transactional
	public AbsenceJustification submitForGuardian(UUID establishmentId, UUID academicYearId, UUID studentId,
		LocalDate startsOn, LocalDate endsOn, String reason, File file, String username) {
		requireLicense(establishmentId);
		var year = calendar.findYearForGuardian(establishmentId, academicYearId);
		String text = reason == null ? "" : reason.strip();
		if (startsOn == null || endsOn == null || endsOn.isBefore(startsOn) || startsOn.isBefore(year.startsOn())
			|| endsOn.isAfter(year.endsOn()) || ChronoUnit.DAYS.between(startsOn, endsOn) >= MAX_DAYS) {
			throw new AttendanceValidationException("The period must be within the academic year and not exceed 90 days");
		}
		if (text.isEmpty() || text.length() > MAX_REASON) {
			throw new AttendanceValidationException("A reason of at most 1000 characters is required");
		}
		justifications.lockStudent(studentId);
		if (justifications.overlaps(studentId, academicYearId, startsOn, endsOn)) {
			throw new AbsenceJustificationConflictException(Reason.OVERLAPPING_REQUEST);
		}
		AbsenceJustification.Document document = null;
		if (file != null) {
			var stored = documents.store(Folder.ABSENCES, file.bytes(), file.name(), file.mediaType());
			document = new AbsenceJustification.Document(stored.fileName(), stored.mediaType(), stored.size(), stored.storageKey());
		}
		UUID id = UUID.randomUUID();
		justifications.save(new AbsenceJustification(id, establishmentId, academicYearId, studentId, null, startsOn, endsOn, text,
			AbsenceJustificationStatus.PENDING, document, username, now(), null, null, null));
		return find(establishmentId, academicYearId, id);
	}

	@Transactional(readOnly = true)
	public List<AbsenceJustification> findForGuardian(UUID establishmentId, UUID academicYearId, UUID studentId) {
		requireLicense(establishmentId);
		return justifications.findByStudent(establishmentId, academicYearId, studentId);
	}

	/** Tant que l'école n'a pas répondu, le tuteur peut retirer sa demande. */
	@Transactional
	public void withdrawForGuardian(UUID establishmentId, UUID academicYearId, UUID studentId, UUID id) {
		requireLicense(establishmentId);
		var item = pending(establishmentId, academicYearId, id, studentId);
		justifications.delete(id);
		if (item.document() != null) {
			documents.deleteOnCommit(Folder.ABSENCES, item.document().storageKey());
		}
	}

	@Transactional(readOnly = true)
	public Download downloadForGuardian(UUID establishmentId, UUID academicYearId, UUID studentId, UUID id) {
		requireLicense(establishmentId);
		var item = find(establishmentId, academicYearId, id);
		if (!item.studentId().equals(studentId)) {
			throw new AttendanceNotFoundException();
		}
		return open(item);
	}

	@Transactional(readOnly = true)
	public ResultPage<AbsenceJustification> search(UUID establishmentId, UUID academicYearId, AbsenceJustificationStatus status,
		int page, int size, EmployeeActor actor) {
		requireStaff(establishmentId, academicYearId, actor);
		if (!ResultPage.accepts(page, size, null)) {
			throw new AttendanceValidationException("Invalid page or size");
		}
		return justifications.findPage(establishmentId, academicYearId, status, page, size);
	}

	@Transactional(readOnly = true)
	public Download download(UUID establishmentId, UUID academicYearId, UUID id, EmployeeActor actor) {
		requireStaff(establishmentId, academicYearId, actor);
		return open(find(establishmentId, academicYearId, id));
	}

	/** Une acceptation justifie les absences déjà pointées ; celles pointées ensuite le sont à la saisie de l'appel. */
	@Transactional
	public AbsenceJustification review(UUID establishmentId, UUID academicYearId, UUID id, boolean accepted, String comment,
		EmployeeActor actor) {
		requireStaff(establishmentId, academicYearId, actor);
		String text = comment == null || comment.isBlank() ? null : comment.strip();
		if (text != null && text.length() > MAX_COMMENT || !accepted && text == null) {
			throw new AttendanceValidationException("A refusal needs a comment of at most 500 characters");
		}
		var item = pending(establishmentId, academicYearId, id, null);
		Instant at = now();
		justifications.review(id, accepted ? AbsenceJustificationStatus.ACCEPTED : AbsenceJustificationStatus.REJECTED,
			text, actor.username(), at);
		if (accepted) {
			justifications.justifyRecordedAbsences(item, actor.username(), at);
		}
		return find(establishmentId, academicYearId, id);
	}

	private AbsenceJustification pending(UUID establishmentId, UUID academicYearId, UUID id, UUID studentId) {
		var item = justifications.findForUpdate(establishmentId, academicYearId, id)
			.filter(found -> studentId == null || found.studentId().equals(studentId)).orElseThrow(AttendanceNotFoundException::new);
		if (!item.pending()) {
			throw new AbsenceJustificationConflictException(Reason.ALREADY_REVIEWED);
		}
		return item;
	}

	private AbsenceJustification find(UUID establishmentId, UUID academicYearId, UUID id) {
		return justifications.find(establishmentId, academicYearId, id).orElseThrow(AttendanceNotFoundException::new);
	}

	private Download open(AbsenceJustification item) {
		if (item.document() == null) {
			throw new AttendanceNotFoundException();
		}
		try {
			return new Download(item.document(), documents.open(Folder.ABSENCES, item.document().storageKey()));
		} catch (IOException exception) {
			throw new AttendanceNotFoundException();
		}
	}

	private void requireStaff(UUID establishmentId, UUID academicYearId, EmployeeActor actor) {
		requireLicense(establishmentId);
		try {
			calendar.findYearForAttendanceHistory(establishmentId, academicYearId, actor);
		} catch (AcademicCalendarNotFoundException exception) {
			throw new AttendanceNotFoundException();
		} catch (AcademicCalendarAccessDeniedException exception) {
			throw new AttendanceAccessDeniedException();
		}
	}

	private void requireLicense(UUID establishmentId) {
		if (!licenses.canAccessFeature(establishmentId, LicenseFeature.ATTENDANCE, Instant.now())) {
			throw new AttendanceAccessDeniedException();
		}
	}

	private static Instant now() { return Instant.now().truncatedTo(ChronoUnit.MICROS); }
}
