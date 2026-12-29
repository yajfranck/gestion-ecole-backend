package com.galactique.gestionecole.assessments.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Contenu d'un bulletin. Une moyenne null signifie qu'aucune note ne permet de la calculer. */
public record ReportCard(UUID studentId, String studentNumber, String nationalStudentNumber, String firstName, String lastName,
	String gender, LocalDate dateOfBirth, Boolean repeating, String className, String classroomName, String academicYearName,
	String scopeName, BigDecimal scale, BigDecimal passingAverage, List<Line> lines, BigDecimal totalPoints,
	BigDecimal totalCoefficients, BigDecimal average, Integer rank, int rankedCount, int studentCount, BigDecimal classAverage,
	BigDecimal lowestAverage, BigDecimal highestAverage, String mention, int justifiedAbsences, int unjustifiedAbsences,
	String appreciation, String decision) {
	public record Line(UUID subjectId, String subject, String teacher, BigDecimal coefficient, List<PeriodAverage> periods,
		BigDecimal average, BigDecimal points, Integer rank, BigDecimal classAverage, BigDecimal lowest, BigDecimal highest,
		String mention) { }

	public record PeriodAverage(String name, BigDecimal average) { }
}
