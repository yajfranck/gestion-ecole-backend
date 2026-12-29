package com.galactique.gestionecole.exams.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record ExamSession(UUID id, ExamType type, String name, LocalDate registrationDeadline, LocalDate startsOn,
	List<Document> documents, Counts counts) {
	/** Pièce demandée ; {@code id} est null à la création. */
	public record Document(UUID id, String label) { }

	public record Counts(int candidates, int submitted, int admitted, int failed, int absent) { }
}
