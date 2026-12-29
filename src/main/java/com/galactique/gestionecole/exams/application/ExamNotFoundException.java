package com.galactique.gestionecole.exams.application;

public class ExamNotFoundException extends RuntimeException {
	public ExamNotFoundException() { super("Exam session or candidate not found"); }
}
