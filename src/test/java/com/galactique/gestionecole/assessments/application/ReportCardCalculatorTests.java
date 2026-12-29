package com.galactique.gestionecole.assessments.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.galactique.gestionecole.assessments.application.ReportCardCalculator.Mark;
import com.galactique.gestionecole.assessments.application.ReportCardCalculator.Period;

class ReportCardCalculatorTests {
	private static final UUID MATH = UUID.randomUUID();
	private static final UUID FRENCH = UUID.randomUUID();
	private static final UUID FIRST = UUID.randomUUID();
	private static final UUID SECOND = UUID.randomUUID();
	private final UUID awa = UUID.randomUUID();
	private final UUID paul = UUID.randomUUID();
	private final UUID marie = UUID.randomUUID();
	private final UUID absent = UUID.randomUUID();

	private static BigDecimal n(String value) { return new BigDecimal(value); }

	private static Mark mark(UUID student, UUID subject, UUID period, String score, String max, String weight) {
		return new Mark(student, subject, period, n(score), n(max), n(weight));
	}

	@Test
	void convertsScoresWeighsThemAndRanksTiesTogether() {
		var results = ReportCardCalculator.calculate(n("20"), List.of(new Period(FIRST, n("1"))), Map.of(MATH, n("4"), FRENCH, n("2")),
			List.of(awa, paul, marie, absent), List.of(
				// 8/10 vaut 16/20 ; 10/20 pèse double : (16 + 2 x 10) / 3 = 12.
				mark(awa, MATH, FIRST, "8", "10", "1"), mark(awa, MATH, FIRST, "10", "20", "2"), mark(awa, FRENCH, FIRST, "15", "20", "1"),
				// Pas de note en français : la moyenne ne porte que sur les mathématiques.
				mark(paul, MATH, FIRST, "13", "20", "1"),
				mark(marie, MATH, FIRST, "0", "20", "1"), mark(marie, FRENCH, FIRST, "10", "20", "1")));
		assertEquals(n("12.00"), results.students().get(awa).subjects().get(MATH).average());
		assertEquals(n("48.00"), results.students().get(awa).subjects().get(MATH).points());
		assertEquals(n("13.00"), results.students().get(awa).average());
		assertEquals(n("13.00"), results.students().get(paul).average());
		assertEquals(1, results.students().get(awa).rank());
		assertEquals(1, results.students().get(paul).rank());
		assertEquals(3, results.students().get(marie).rank());
		assertEquals(n("3.33"), results.students().get(marie).average());
		assertNull(results.students().get(absent).average());
		assertNull(results.students().get(absent).rank());
		assertEquals(3, results.overall().count());
		assertEquals(n("9.78"), results.overall().average());
		assertEquals(n("0.00"), results.subjects().get(MATH).lowest());
	}

	@Test
	void aTermIsTheWeightedAverageOfItsRecordedPeriods() {
		var results = ReportCardCalculator.calculate(n("20"), List.of(new Period(FIRST, n("1")), new Period(SECOND, n("3"))), Map.of(MATH, n("1")),
			List.of(awa, paul), List.of(mark(awa, MATH, FIRST, "8", "20", "1"), mark(awa, MATH, SECOND, "16", "20", "1"),
				mark(paul, MATH, FIRST, "11", "20", "1")));
		assertEquals(n("14.00"), results.students().get(awa).average());
		assertEquals(Map.of(FIRST, n("8.00"), SECOND, n("16.00")), results.students().get(awa).subjects().get(MATH).periods());
		assertEquals(n("11.00"), results.students().get(paul).average());
	}
}
