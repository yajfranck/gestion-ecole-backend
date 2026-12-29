package com.galactique.gestionecole.assessments.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import com.galactique.gestionecole.assessments.application.AssessmentService;
import com.galactique.gestionecole.assessments.application.GradeException;
import com.galactique.gestionecole.assessments.application.GradingConfigurationService;
import com.galactique.gestionecole.assessments.application.ReportCardService;
import com.galactique.gestionecole.assessments.domain.Assessment;
import com.galactique.gestionecole.assessments.domain.GradeRepository;
import com.galactique.gestionecole.assessments.domain.GradingSettings;
import com.galactique.gestionecole.assessments.domain.ReportCard;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class GradeDtos {
	private GradeDtos() { }

	public record MentionDto(@NotNull BigDecimal minimum, @NotBlank @Size(max = 60) String label) { }

	public record WeightedPeriodDto(@NotNull UUID periodId, @NotNull BigDecimal weight) { }

	public record TermDto(UUID id, @NotBlank @Size(max = 100) String name, @NotEmpty List<@Valid @NotNull WeightedPeriodDto> periods) { }

	public record SaveSettingsRequest(@NotNull BigDecimal scale, @NotNull BigDecimal passingAverage,
		@NotNull @Size(max = 20) List<@Valid @NotNull MentionDto> mentions, @NotNull @Size(max = 12) List<@Valid @NotNull TermDto> terms) {
		public GradingSettings toSettings() {
			return new GradingSettings(scale, passingAverage, mentions.stream().map(item -> new GradingSettings.Mention(item.minimum(), item.label().strip())).toList(),
				terms.stream().map(term -> new GradingSettings.Term(term.id(), term.name(), term.periods().stream()
					.map(period -> new GradingSettings.WeightedPeriod(period.periodId(), period.weight())).toList())).toList());
		}
	}

	public record PeriodDto(UUID id, String name, LocalDate startsOn, LocalDate endsOn) { }

	public record SettingsResponse(BigDecimal scale, BigDecimal passingAverage, List<MentionDto> mentions, List<TermDto> terms, List<PeriodDto> periods) {
		public static SettingsResponse from(GradingConfigurationService.Configuration value) {
			var settings = value.settings();
			return new SettingsResponse(settings.scale(), settings.passingAverage(),
				settings.mentions().stream().map(item -> new MentionDto(item.minimum(), item.label())).toList(),
				settings.terms().stream().map(term -> new TermDto(term.id(), term.name(), term.periods().stream()
					.map(period -> new WeightedPeriodDto(period.periodId(), period.weight())).toList())).toList(),
				value.periods().stream().map(item -> new PeriodDto(item.id(), item.name(), item.startsOn(), item.endsOn())).toList());
		}
	}

	/** {@code coefficient} null : pas encore fixé, compté comme 1. */
	public record SubjectCoefficientDto(@NotNull UUID subjectId, String subjectName, @NotNull BigDecimal coefficient) {
		public static SubjectCoefficientDto from(GradeRepository.ClassSubject value) {
			return new SubjectCoefficientDto(value.id(), value.name(), value.coefficient());
		}
	}

	public record SaveCoefficientsRequest(@NotNull List<@Valid @NotNull SubjectCoefficientDto> coefficients) {
		public Map<UUID, BigDecimal> toMap() { return map(coefficients, SubjectCoefficientDto::subjectId, SubjectCoefficientDto::coefficient); }
	}

	public record AssessmentRequest(@NotNull UUID subjectId, @NotNull UUID periodId, @NotBlank @Size(max = 120) String title,
		@NotNull LocalDate assessedOn, @NotNull BigDecimal maxScore, @NotNull BigDecimal weight) {
		public AssessmentService.Input toInput() {
			return new AssessmentService.Input(subjectId, periodId, title, assessedOn, maxScore, weight);
		}
	}

	public record AssessmentResponse(UUID id, UUID classroomId, UUID subjectId, UUID periodId, String title, LocalDate assessedOn,
		BigDecimal maxScore, BigDecimal weight, long version, int recordedScores) {
		public static AssessmentResponse from(Assessment value) {
			return new AssessmentResponse(value.id(), value.classroomId(), value.subjectId(), value.periodId(), value.title(),
				value.assessedOn(), value.maxScore(), value.weight(), value.version(), value.recordedScores());
		}
	}

	public record StudentScoreResponse(UUID studentId, String studentNumber, String firstName, String lastName, BigDecimal score, boolean absent) { }

	public record ScoreSheetResponse(AssessmentResponse assessment, List<StudentScoreResponse> scores) {
		public static ScoreSheetResponse from(AssessmentService.ScoreSheet value) {
			return new ScoreSheetResponse(AssessmentResponse.from(value.assessment()), value.scores().stream().map(item ->
				new StudentScoreResponse(item.student().id(), item.student().studentNumber(), item.student().firstName(), item.student().lastName(),
					item.score() == null ? null : item.score().value(), item.score() != null && item.score().absent())).toList());
		}
	}

	public record ScoreInput(@NotNull UUID studentId, BigDecimal score, Boolean absent) { }

	public record SaveScoresRequest(@NotNull Long expectedVersion, @NotNull @Size(max = 500) List<@Valid @NotNull ScoreInput> scores) {
		public Map<UUID, GradeRepository.Score> toMap() {
			return map(scores, ScoreInput::studentId, item -> new GradeRepository.Score(item.score(), Boolean.TRUE.equals(item.absent())));
		}
	}

	public record CouncilInput(@NotNull UUID studentId, @Size(max = 500) String appreciation, @Size(max = 100) String decision) { }

	public record SaveCouncilRequest(@NotNull @Size(max = 500) List<@Valid @NotNull CouncilInput> entries) {
		public Map<UUID, GradeRepository.Council> toMap() {
			return map(entries, CouncilInput::studentId, item -> new GradeRepository.Council(blankToNull(item.appreciation()), blankToNull(item.decision())));
		}
	}

	public record ClassResultsResponse(UUID classroomId, String classroomName, String className, UUID scopeId, String scopeName,
		boolean published, List<ReportCard> cards) {
		public static ClassResultsResponse from(ReportCardService.ClassResults value) {
			return new ClassResultsResponse(value.room().id(), value.room().name(), value.room().className(), value.scopeId(), value.scopeName(),
				value.published(), value.cards());
		}
	}

	public record GuardianReportCardResponse(UUID id, Instant publishedAt, ReportCard content) {
		public static GuardianReportCardResponse from(ReportCardService.IssuedCard value) {
			return new GuardianReportCardResponse(value.card().id(), value.card().publishedAt(), value.content());
		}
	}

	private static <T, V> Map<UUID, V> map(List<T> items, Function<T, UUID> key, Function<T, V> value) {
		var result = new HashMap<UUID, V>();
		items.forEach(item -> result.put(key.apply(item), value.apply(item)));
		if (result.size() != items.size()) {
			throw new GradeException(GradeException.Reason.INVALID_REQUEST, "An item is listed twice");
		}
		return result;
	}

	private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value.strip(); }
}
