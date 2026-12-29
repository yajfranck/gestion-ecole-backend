package com.galactique.gestionecole.assessments.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.assessments.domain.GradeRepository;
import com.galactique.gestionecole.assessments.domain.GradeRepository.ClassSubject;
import com.galactique.gestionecole.assessments.domain.GradingSettings;
import com.galactique.gestionecole.assessments.domain.GradingSettings.Mention;
import com.galactique.gestionecole.assessments.domain.GradingSettings.Term;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClassRepository;

@Service
public class GradingConfigurationService {
	public record Configuration(GradingSettings settings, List<GradeRepository.Period> periods) { }

	private static final BigDecimal MAX_SCALE = new BigDecimal("100");

	private final GradeRepository grades;
	private final GradeAccess access;
	private final SchoolClassRepository classes;
	private final Clock clock;

	public GradingConfigurationService(GradeRepository grades, GradeAccess access, SchoolClassRepository classes, Clock clock) {
		this.grades = grades;
		this.access = access;
		this.classes = classes;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public Configuration find(UUID establishmentId, UUID academicYearId, GradeActor actor) {
		access.requireYear(establishmentId, academicYearId, actor);
		return configuration(academicYearId);
	}

	/** Un trimestre sans identifiant est créé ; un trimestre dont un bulletin est publié ne peut plus changer de périodes. */
	@Transactional
	public Configuration save(UUID establishmentId, UUID academicYearId, GradingSettings requested, GradeActor actor) {
		access.requireYear(establishmentId, academicYearId, actor);
		var settings = new GradingSettings(requested.scale(), requested.passingAverage(), requested.mentions(), requested.terms().stream()
			.map(term -> new Term(term.id() == null ? UUID.randomUUID() : term.id(), term.name().strip(), term.periods())).toList());
		validate(academicYearId, settings);
		grades.saveSettings(establishmentId, academicYearId, settings, actor.username(), clock.instant());
		return configuration(academicYearId);
	}

	@Transactional(readOnly = true)
	public List<ClassSubject> findSubjects(UUID establishmentId, UUID academicYearId, UUID schoolClassId, GradeActor actor) {
		access.requireYear(establishmentId, academicYearId, actor);
		requireClass(establishmentId, schoolClassId);
		return grades.findSubjects(establishmentId, academicYearId, schoolClassId);
	}

	@Transactional
	public List<ClassSubject> saveCoefficients(UUID establishmentId, UUID academicYearId, UUID schoolClassId,
		Map<UUID, BigDecimal> coefficients, GradeActor actor) {
		access.requireYear(establishmentId, academicYearId, actor);
		requireClass(establishmentId, schoolClassId);
		Set<UUID> known = grades.findSubjects(establishmentId, academicYearId, schoolClassId).stream().map(ClassSubject::id).collect(Collectors.toSet());
		if (!known.containsAll(coefficients.keySet())) {
			throw GradeException.invalid("Every subject must belong to the class");
		}
		if (coefficients.values().stream().anyMatch(value -> value == null || value.signum() <= 0 || value.compareTo(MAX_SCALE) > 0 || value.stripTrailingZeros().scale() > 2)) {
			throw GradeException.invalid("A coefficient must be positive, with at most two decimals");
		}
		grades.saveCoefficients(academicYearId, schoolClassId, coefficients);
		return grades.findSubjects(establishmentId, academicYearId, schoolClassId);
	}

	private void requireClass(UUID establishmentId, UUID schoolClassId) {
		classes.findIncludingArchivedByIdAndEstablishmentId(schoolClassId, establishmentId).orElseThrow(GradeNotFoundException::new);
	}

	private Configuration configuration(UUID academicYearId) {
		return new Configuration(grades.findSettings(academicYearId).orElseGet(() -> GradingSettings.defaults(List.of())),
			grades.findPeriods(academicYearId));
	}

	private void validate(UUID academicYearId, GradingSettings settings) {
		if (settings.scale().signum() <= 0 || settings.scale().compareTo(MAX_SCALE) > 0 || settings.passingAverage().signum() < 0
			|| settings.passingAverage().compareTo(settings.scale()) > 0) {
			throw GradeException.invalid("The scale must be between 0 and 100, and the passing average within the scale");
		}
		var minimums = new HashSet<BigDecimal>();
		for (Mention mention : settings.mentions()) {
			if (mention.minimum().signum() < 0 || mention.minimum().compareTo(settings.scale()) > 0 || !minimums.add(mention.minimum().stripTrailingZeros())) {
				throw GradeException.invalid("Each mention needs a distinct minimum within the scale");
			}
		}
		Set<UUID> periods = grades.findPeriods(academicYearId).stream().map(GradeRepository.Period::id).collect(Collectors.toSet());
		var used = new HashSet<UUID>();
		for (Term term : settings.terms()) {
			if (term.periods().isEmpty() || term.periods().stream().anyMatch(period -> !periods.contains(period.periodId())
				|| !used.add(period.periodId()) || period.weight().signum() <= 0)) {
				throw GradeException.invalid("Each term needs periods of this year, each used once with a positive weight");
			}
		}
		List<Term> current = grades.findSettings(academicYearId).map(GradingSettings::terms).orElse(List.of());
		Set<UUID> owned = current.stream().map(Term::id).collect(Collectors.toSet());
		// Un identifiant inconnu viendrait d'une autre année ou d'une autre école.
		Set<UUID> requested = settings.terms().stream().map(Term::id).collect(Collectors.toSet());
		if (requested.size() != settings.terms().size()) {
			throw GradeException.invalid("A term is listed twice");
		}
		var published = new ArrayList<>(grades.findPublishedScopes(academicYearId));
		for (Term term : current) {
			if (published.contains(term.id()) && settings.terms().stream().noneMatch(item -> item.id().equals(term.id()) && samePeriods(item, term))) {
				throw new GradeException(GradeException.Reason.GRADES_PUBLISHED, "A term with published report cards cannot change");
			}
		}
		if (settings.terms().stream().anyMatch(term -> !owned.contains(term.id()) && grades.termExists(term.id()))) {
			throw GradeException.invalid("Unknown term");
		}
	}

	private static boolean samePeriods(Term left, Term right) {
		return weights(left).equals(weights(right));
	}

	private static Map<UUID, BigDecimal> weights(Term term) {
		return term.periods().stream().collect(Collectors.toMap(GradingSettings.WeightedPeriod::periodId, period -> period.weight().stripTrailingZeros()));
	}
}
