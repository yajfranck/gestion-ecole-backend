package com.galactique.gestionecole.exams.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.galactique.gestionecole.exams.application.ExamService;
import com.galactique.gestionecole.exams.domain.ExamCandidate;
import com.galactique.gestionecole.exams.domain.ExamResult;
import com.galactique.gestionecole.exams.domain.ExamSession;
import com.galactique.gestionecole.exams.domain.ExamType;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class ExamDtos {
	private ExamDtos() { }

	public record DocumentDto(UUID id, @NotBlank @Size(max = 120) String label) { }

	public record SaveSessionRequest(@NotNull ExamType type, @NotBlank @Size(max = 120) String name, LocalDate registrationDeadline,
		LocalDate startsOn, @NotNull @Size(max = 30) List<@Valid @NotNull DocumentDto> documents) {
		public ExamService.SessionInput toInput() {
			return new ExamService.SessionInput(type, name, registrationDeadline, startsOn,
				documents.stream().map(item -> new ExamSession.Document(item.id(), item.label())).toList());
		}
	}

	public record SessionResponse(UUID id, ExamType type, String name, LocalDate registrationDeadline, LocalDate startsOn,
		List<DocumentDto> documents, int candidates, int submitted, int admitted, int failed, int absent) {
		public static SessionResponse from(ExamSession value) {
			var counts = value.counts();
			return new SessionResponse(value.id(), value.type(), value.name(), value.registrationDeadline(), value.startsOn(),
				value.documents().stream().map(item -> new DocumentDto(item.id(), item.label())).toList(),
				counts.candidates(), counts.submitted(), counts.admitted(), counts.failed(), counts.absent());
		}
	}

	public record RegisterCandidatesRequest(@NotEmpty @Size(max = 500) Set<@NotNull UUID> studentIds) { }

	public record StudentResponse(UUID id, String studentNumber, String nationalStudentNumber, String firstName, String lastName, String gender,
		LocalDate dateOfBirth, String placeOfBirth, String className, String classroomName, boolean activeEnrollment) {
		public static StudentResponse from(ExamCandidate.Student value) {
			return new StudentResponse(value.id(), value.studentNumber(), value.nationalStudentNumber(), value.firstName(), value.lastName(), value.gender(),
				value.dateOfBirth(), value.placeOfBirth(), value.className(), value.classroomName(), value.activeEnrollment());
		}
	}

	public record FeeResponse(String currency, BigDecimal billed, BigDecimal paid) { }

	/** {@code fees} est null si l'appelant ne peut pas lire les frais. */
	public record CandidateResponse(UUID id, StudentResponse student, Set<UUID> receivedDocumentIds, String candidateNumber, String center, String series,
		LocalDate submittedOn, ExamResult result, String mention, List<FeeResponse> fees) {
		public static CandidateResponse from(ExamCandidate value, boolean finance) {
			var details = value.details();
			return new CandidateResponse(value.id(), StudentResponse.from(value.student()), value.receivedDocumentIds(), details.candidateNumber(),
				details.center(), details.series(), details.submittedOn(), details.result(), details.mention(),
				finance ? value.fees().stream().map(fee -> new FeeResponse(fee.currency(), fee.billed(), fee.paid())).toList() : null);
		}
	}

	public record UpdateCandidateRequest(@NotNull @Size(max = 30) Set<@NotNull UUID> receivedDocumentIds, @Size(max = 40) String candidateNumber,
		@Size(max = 120) String center, @Size(max = 40) String series, LocalDate submittedOn, @NotNull ExamResult result, @Size(max = 60) String mention) {
		public ExamCandidate.Details toDetails() { return new ExamCandidate.Details(candidateNumber, center, series, submittedOn, result, mention); }
	}
}
