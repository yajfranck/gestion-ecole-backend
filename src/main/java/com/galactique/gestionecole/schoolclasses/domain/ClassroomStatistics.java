package com.galactique.gestionecole.schoolclasses.domain;

/** {@code unassignedStudentCount} : inscriptions actives de la classe sans salle pour l'année. */
public record ClassroomStatistics(long classroomCount, long totalCapacity, long enrolledStudentCount,
	long unassignedStudentCount) {
	public static ClassroomStatistics empty() {
		return new ClassroomStatistics(0, 0, 0, 0);
	}
}
