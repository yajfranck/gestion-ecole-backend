package com.galactique.gestionecole.exams.application;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.exams.application.ExamException.Reason;
import com.galactique.gestionecole.exams.domain.ExamCandidate;
import com.galactique.gestionecole.exams.domain.ExamRepository;
import com.galactique.gestionecole.exams.domain.ExamResult;
import com.galactique.gestionecole.exams.domain.ExamSession;
import com.galactique.gestionecole.exams.domain.ExamType;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.modules.domain.SchoolModule;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYear;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.security.application.CallerScopeService;

/** Suivi interne des examens officiels ; l'inscription légale reste faite auprès de l'administration. */
@Service
public class ExamService {
	/** {@code finance} : l'appelant peut lire les frais de scolarité. */
	public record Actor(String username, boolean finance) { }

	public record SessionInput(ExamType type, String name, LocalDate registrationDeadline, LocalDate startsOn, UUID feeTypeId,
		List<ExamSession.Document> documents) { }

	/** Dossier d'examen d'un seul élève. */
	public record StudentExam(ExamSession session, ExamCandidate candidate, boolean feesVisible) { }

	private final ExamRepository exams;
	private final CallerScopeService callerScope;
	private final LicenseApplicationService licenses;
	private final AcademicYearRepository years;
	private final Clock clock;

	public ExamService(ExamRepository exams, CallerScopeService callerScope, LicenseApplicationService licenses, AcademicYearRepository years, Clock clock) {
		this.exams = exams;
		this.callerScope = callerScope;
		this.licenses = licenses;
		this.years = years;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public List<ExamSession> findSessions(UUID establishmentId, UUID academicYearId, Actor actor) {
		requireYear(establishmentId, academicYearId, actor);
		return exams.findSessions(establishmentId, academicYearId);
	}

	@Transactional
	public ExamSession create(UUID establishmentId, UUID academicYearId, SessionInput input, Actor actor) {
		requireYear(establishmentId, academicYearId, actor);
		requireFeeType(establishmentId, input.feeTypeId(), null);
		var session = session(UUID.randomUUID(), academicYearId, input, Set.of());
		exams.insertSession(establishmentId, academicYearId, session, actor.username(), clock.instant());
		return requireSession(establishmentId, academicYearId, session.id());
	}

	@Transactional
	public ExamSession update(UUID establishmentId, UUID academicYearId, UUID sessionId, SessionInput input, Actor actor) {
		requireYear(establishmentId, academicYearId, actor);
		exams.lockSession(sessionId);
		var current = requireSession(establishmentId, academicYearId, sessionId);
		requireFeeType(establishmentId, input.feeTypeId(), current.feeType());
		var known = current.documents().stream().map(ExamSession.Document::id).collect(Collectors.toSet());
		var session = session(sessionId, academicYearId, input, known);
		var removed = new HashSet<>(known);
		session.documents().forEach(document -> removed.remove(document.id()));
		if (!removed.isEmpty() && exams.documentReceived(removed)) {
			throw new ExamException(Reason.DOCUMENT_RECEIVED, "A document already received from a candidate cannot be removed");
		}
		exams.updateSession(session, actor.username(), clock.instant());
		return requireSession(establishmentId, academicYearId, sessionId);
	}

	@Transactional
	public void delete(UUID establishmentId, UUID academicYearId, UUID sessionId, Actor actor) {
		requireYear(establishmentId, academicYearId, actor);
		exams.lockSession(sessionId);
		if (requireSession(establishmentId, academicYearId, sessionId).counts().candidates() > 0) {
			throw new ExamException(Reason.SESSION_HAS_CANDIDATES, "Remove the candidates before deleting the session");
		}
		exams.deleteSession(sessionId);
	}

	@Transactional(readOnly = true)
	public List<ExamCandidate> findCandidates(UUID establishmentId, UUID academicYearId, UUID sessionId, Actor actor) {
		requireYear(establishmentId, academicYearId, actor);
		requireSession(establishmentId, academicYearId, sessionId);
		var candidates = exams.findCandidates(academicYearId, sessionId);
		if (!actor.finance()) {
			return candidates;
		}
		Map<UUID, List<ExamCandidate.Fee>> fees = exams.findFees(establishmentId, academicYearId, sessionId);
		return candidates.stream().map(item -> new ExamCandidate(item.id(), item.student(), item.receivedDocumentIds(), item.details(),
			fees.getOrDefault(item.student().id(), List.of()))).toList();
	}

	/** L'appelant a déjà vérifié le lien du tuteur avec l'élève. Les frais suivent le module Scolarité de l'école. */
	@Transactional(readOnly = true)
	public List<StudentExam> findForGuardian(UUID establishmentId, UUID academicYearId, UUID studentId) {
		requireModule(establishmentId);
		boolean fees = licenses.canUseModule(establishmentId, SchoolModule.TUITION, clock.instant());
		return exams.findSessionIds(establishmentId, academicYearId, studentId).stream().map(sessionId -> {
			var item = exams.findCandidate(academicYearId, sessionId, studentId).orElseThrow(ExamNotFoundException::new);
			return new StudentExam(requireSession(establishmentId, academicYearId, sessionId), new ExamCandidate(item.id(), item.student(),
				item.receivedDocumentIds(), item.details(), fees ? exams.findStudentFees(establishmentId, academicYearId, sessionId, studentId) : List.of()), fees);
		}).toList();
	}

	@Transactional(readOnly = true)
	public List<ExamCandidate.Student> findEligible(UUID establishmentId, UUID academicYearId, UUID sessionId, UUID schoolClassId, Actor actor) {
		requireYear(establishmentId, academicYearId, actor);
		requireSession(establishmentId, academicYearId, sessionId);
		return exams.findEligible(establishmentId, academicYearId, sessionId, schoolClassId);
	}

	/** Ajoute des candidats ; un élève déjà inscrit à la session est ignoré, ce qui rend l'appel rejouable. */
	@Transactional
	public List<ExamCandidate> register(UUID establishmentId, UUID academicYearId, UUID sessionId, Set<UUID> studentIds, Actor actor) {
		requireYear(establishmentId, academicYearId, actor);
		exams.lockSession(sessionId);
		requireSession(establishmentId, academicYearId, sessionId);
		if (!exams.findEnrolled(establishmentId, academicYearId, studentIds).equals(studentIds)) {
			throw new ExamNotFoundException();
		}
		var present = exams.findCandidates(academicYearId, sessionId).stream().map(item -> item.student().id()).collect(Collectors.toSet());
		studentIds.stream().filter(id -> !present.contains(id)).forEach(id -> exams.insertCandidate(sessionId, id, actor.username(), clock.instant()));
		return findCandidates(establishmentId, academicYearId, sessionId, actor);
	}

	@Transactional
	public ExamCandidate updateCandidate(UUID establishmentId, UUID academicYearId, UUID sessionId, UUID candidateId, ExamCandidate.Details input,
		Set<UUID> documentIds, Actor actor) {
		requireYear(establishmentId, academicYearId, actor);
		exams.lockSession(sessionId);
		var session = requireSession(establishmentId, academicYearId, sessionId);
		requireCandidate(academicYearId, sessionId, candidateId);
		if (!session.documents().stream().map(ExamSession.Document::id).collect(Collectors.toSet()).containsAll(documentIds)) {
			throw new ExamException(Reason.INVALID_REQUEST, "Unknown document for this session");
		}
		var details = new ExamCandidate.Details(blankToNull(input.candidateNumber()), blankToNull(input.center()), blankToNull(input.series()),
			input.submittedOn(), input.result(), input.result() == ExamResult.ADMITTED ? blankToNull(input.mention()) : null);
		if (details.candidateNumber() != null && exams.candidateNumberExists(sessionId, details.candidateNumber(), candidateId)) {
			throw new ExamException(Reason.CANDIDATE_NUMBER_TAKEN, "This candidate number is already used in the session");
		}
		exams.updateCandidate(sessionId, candidateId, details, documentIds, actor.username(), clock.instant());
		return findCandidates(establishmentId, academicYearId, sessionId, actor).stream().filter(item -> item.id().equals(candidateId)).findFirst()
			.orElseThrow(ExamNotFoundException::new);
	}

	@Transactional
	public void removeCandidate(UUID establishmentId, UUID academicYearId, UUID sessionId, UUID candidateId, Actor actor) {
		requireYear(establishmentId, academicYearId, actor);
		exams.lockSession(sessionId);
		requireSession(establishmentId, academicYearId, sessionId);
		if (requireCandidate(academicYearId, sessionId, candidateId).details().result() != ExamResult.PENDING) {
			throw new ExamException(Reason.CANDIDATE_HAS_RESULT, "A candidate with a result cannot be removed");
		}
		exams.deleteCandidate(candidateId);
	}

	/** Liste des candidats pour un tableur : colonnes stables, séparées par des points-virgules. */
	@Transactional(readOnly = true)
	public byte[] export(UUID establishmentId, UUID academicYearId, UUID sessionId, Actor actor) {
		var candidates = findCandidates(establishmentId, academicYearId, sessionId, actor);
		var documents = requireSession(establishmentId, academicYearId, sessionId).documents();
		var csv = new StringBuilder("\ufeff");
		line(csv, Stream.concat(Stream.of("N° candidat", "Matricule national", "Matricule école", "Nom", "Prénom", "Sexe", "Né(e) le", "Lieu de naissance",
			"Classe", "Salle", "Série", "Centre", "Dossier déposé le", "Résultat", "Mention"), documents.stream().map(ExamSession.Document::label)));
		for (var item : candidates) {
			var student = item.student();
			var details = item.details();
			line(csv, Stream.concat(Stream.of(details.candidateNumber(), student.nationalStudentNumber(), student.studentNumber(), student.lastName(),
				student.firstName(), "MALE".equals(student.gender()) ? "M" : "FEMALE".equals(student.gender()) ? "F" : null, student.dateOfBirth(),
				student.placeOfBirth(), student.className(), student.classroomName(), details.series(), details.center(), details.submittedOn(),
				label(details.result()), details.mention()), documents.stream().map(document -> item.receivedDocumentIds().contains(document.id()) ? "Oui" : "Non")));
		}
		return csv.toString().getBytes(StandardCharsets.UTF_8);
	}

	private void requireYear(UUID establishmentId, UUID academicYearId, Actor actor) {
		callerScope.requireEstablishment(actor.username(), establishmentId);
		requireModule(establishmentId);
		years.findByIdAndEstablishmentId(academicYearId, establishmentId).filter(AcademicYear::enabled).orElseThrow(ExamNotFoundException::new);
	}

	private void requireModule(UUID establishmentId) {
		if (!licenses.canUseModule(establishmentId, SchoolModule.EXAMS, clock.instant())) {
			throw new AccessDeniedException("Exams module or license is not available");
		}
	}

	/** Un type désactivé depuis reste accepté s'il était déjà choisi : modifier une date ne doit pas être refusé. */
	private void requireFeeType(UUID establishmentId, UUID feeTypeId, ExamSession.FeeType current) {
		if (feeTypeId != null && (current == null || !feeTypeId.equals(current.id())) && !exams.feeTypeAvailable(establishmentId, feeTypeId)) {
			throw new ExamException(Reason.FEE_TYPE_UNAVAILABLE, "This fee type is not available in the school");
		}
	}

	private ExamSession requireSession(UUID establishmentId, UUID academicYearId, UUID sessionId) {
		return exams.findSession(establishmentId, academicYearId, sessionId).orElseThrow(ExamNotFoundException::new);
	}

	private ExamCandidate requireCandidate(UUID academicYearId, UUID sessionId, UUID candidateId) {
		return exams.findCandidates(academicYearId, sessionId).stream().filter(item -> item.id().equals(candidateId)).findFirst()
			.orElseThrow(ExamNotFoundException::new);
	}

	private ExamSession session(UUID id, UUID academicYearId, SessionInput input, Set<UUID> knownDocuments) {
		String name = input.name().strip();
		if (exams.nameExists(academicYearId, name, id)) {
			throw new ExamException(Reason.NAME_TAKEN, "A session with this name already exists for the year");
		}
		if (input.registrationDeadline() != null && input.startsOn() != null && input.registrationDeadline().isAfter(input.startsOn())) {
			throw new ExamException(Reason.INVALID_REQUEST, "Registration cannot close after the exam starts");
		}
		var documents = input.documents().stream().map(item -> new ExamSession.Document(item.id() == null ? UUID.randomUUID() : item.id(), item.label().strip())).toList();
		if (input.documents().stream().map(ExamSession.Document::id).filter(Objects::nonNull).anyMatch(item -> !knownDocuments.contains(item))
			|| documents.stream().map(ExamSession.Document::id).distinct().count() != documents.size()
			|| documents.stream().map(item -> item.label().toLowerCase(java.util.Locale.ROOT)).distinct().count() != documents.size()) {
			throw new ExamException(Reason.INVALID_REQUEST, "Unknown or duplicated document");
		}
		return new ExamSession(id, input.type(), name, input.registrationDeadline(), input.startsOn(),
			input.feeTypeId() == null ? null : new ExamSession.FeeType(input.feeTypeId(), null), documents, null);
	}

	private static String label(ExamResult result) {
		return switch (result) {
			case PENDING -> "En attente";
			case ADMITTED -> "Admis";
			case FAILED -> "Refusé";
			case ABSENT -> "Absent";
		};
	}

	private static void line(StringBuilder csv, Stream<?> cells) {
		csv.append(cells.map(ExamService::cell).collect(Collectors.joining(";"))).append("\r\n");
	}

	/** Une valeur commençant par un signe de formule est neutralisée : un tableur l'exécuterait. */
	private static String cell(Object value) {
		String text = value == null ? "" : value.toString();
		String stripped = text.stripLeading();
		if (!stripped.isEmpty() && "=+-@".indexOf(stripped.charAt(0)) >= 0 || text.startsWith("\t") || text.startsWith("\r")) {
			text = "'" + text;
		}
		return "\"" + text.replace("\"", "\"\"") + "\"";
	}

	private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value.strip(); }
}
