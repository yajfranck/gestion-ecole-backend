package com.galactique.gestionecole.assessments.application;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Moyennes et rangs d'une salle. Seules les notes saisies comptent : une matière sans note n'entre pas dans la moyenne
 * générale. Les moyennes des matières sont arrondies avant d'être multipliées, pour que le bulletin se recalcule à la main.
 */
final class ReportCardCalculator {
	record Mark(UUID studentId, UUID subjectId, UUID periodId, BigDecimal score, BigDecimal maxScore, BigDecimal weight) { }

	record Period(UUID id, BigDecimal weight) { }

	record Statistics(BigDecimal average, BigDecimal lowest, BigDecimal highest, int count) { }

	record SubjectResult(Map<UUID, BigDecimal> periods, BigDecimal average, BigDecimal points, Integer rank) { }

	record StudentResult(Map<UUID, SubjectResult> subjects, BigDecimal points, BigDecimal coefficients, BigDecimal average, Integer rank) { }

	record Results(Map<UUID, StudentResult> students, Map<UUID, Statistics> subjects, Statistics overall) { }

	private ReportCardCalculator() { }

	static Results calculate(BigDecimal scale, List<Period> periods, Map<UUID, BigDecimal> coefficients, List<UUID> students,
		List<Mark> marks) {
		Map<List<UUID>, BigDecimal[]> sums = new HashMap<>();
		for (Mark mark : marks) {
			BigDecimal scaled = mark.score().multiply(scale).divide(mark.maxScore(), MathContext.DECIMAL64);
			add(sums, List.of(mark.studentId(), mark.subjectId(), mark.periodId()), scaled, mark.weight());
		}
		Map<UUID, Map<UUID, BigDecimal>> averages = new HashMap<>();
		Map<List<UUID>, Map<UUID, BigDecimal>> byPeriod = new HashMap<>();
		for (UUID subject : coefficients.keySet()) {
			Map<UUID, BigDecimal> subjectAverages = new HashMap<>();
			for (UUID student : students) {
				Map<List<UUID>, BigDecimal[]> total = new HashMap<>();
				Map<UUID, BigDecimal> values = new HashMap<>();
				for (Period period : periods) {
					BigDecimal value = quotient(sums.get(List.of(student, subject, period.id())));
					if (value != null) {
						values.put(period.id(), round(value));
						add(total, List.of(), value, period.weight());
					}
				}
				byPeriod.put(List.of(student, subject), values);
				BigDecimal average = quotient(total.get(List.<UUID>of()));
				if (average != null) {
					subjectAverages.put(student, round(average));
				}
			}
			averages.put(subject, subjectAverages);
		}
		Map<UUID, BigDecimal> general = new HashMap<>();
		Map<UUID, BigDecimal[]> totals = new HashMap<>();
		for (UUID student : students) {
			BigDecimal points = BigDecimal.ZERO;
			BigDecimal weights = BigDecimal.ZERO;
			for (var entry : coefficients.entrySet()) {
				BigDecimal average = averages.get(entry.getKey()).get(student);
				if (average != null) {
					points = points.add(average.multiply(entry.getValue()));
					weights = weights.add(entry.getValue());
				}
			}
			totals.put(student, new BigDecimal[] {round(points), weights});
			if (weights.signum() > 0) {
				general.put(student, points.divide(weights, 2, RoundingMode.HALF_UP));
			}
		}
		Map<UUID, Map<UUID, Integer>> subjectRanks = new HashMap<>();
		Map<UUID, Statistics> statistics = new HashMap<>();
		averages.forEach((subject, values) -> {
			subjectRanks.put(subject, ranks(values));
			statistics.put(subject, statistics(values.values()));
		});
		Map<UUID, Integer> ranks = ranks(general);
		Map<UUID, StudentResult> results = new HashMap<>();
		for (UUID student : students) {
			Map<UUID, SubjectResult> subjects = new HashMap<>();
			coefficients.forEach((subject, coefficient) -> {
				BigDecimal average = averages.get(subject).get(student);
				subjects.put(subject, new SubjectResult(byPeriod.get(List.of(student, subject)), average,
					average == null ? null : round(average.multiply(coefficient)), subjectRanks.get(subject).get(student)));
			});
			results.put(student, new StudentResult(subjects, totals.get(student)[0], totals.get(student)[1], general.get(student),
				ranks.get(student)));
		}
		return new Results(results, statistics, statistics(general.values()));
	}

	/** Deux moyennes égales partagent le rang ; le suivant est décalé : 1, 1, 3. */
	private static Map<UUID, Integer> ranks(Map<UUID, BigDecimal> averages) {
		Map<UUID, Integer> ranks = new HashMap<>();
		averages.forEach((student, average) -> ranks.put(student,
			1 + (int) averages.values().stream().filter(other -> other.compareTo(average) > 0).count()));
		return ranks;
	}

	private static Statistics statistics(Collection<BigDecimal> values) {
		var known = new ArrayList<>(values.stream().filter(Objects::nonNull).sorted().toList());
		if (known.isEmpty()) {
			return new Statistics(null, null, null, 0);
		}
		return new Statistics(known.stream().reduce(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal.valueOf(known.size()), 2,
			RoundingMode.HALF_UP), known.getFirst(), known.getLast(), known.size());
	}

	private static void add(Map<List<UUID>, BigDecimal[]> sums, List<UUID> key, BigDecimal value, BigDecimal weight) {
		var sum = sums.computeIfAbsent(key, ignored -> new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
		sum[0] = sum[0].add(value.multiply(weight));
		sum[1] = sum[1].add(weight);
	}

	private static BigDecimal quotient(BigDecimal[] sum) {
		return sum == null ? null : sum[0].divide(sum[1], MathContext.DECIMAL64);
	}

	private static BigDecimal round(BigDecimal value) {
		return value.setScale(2, RoundingMode.HALF_UP);
	}
}
