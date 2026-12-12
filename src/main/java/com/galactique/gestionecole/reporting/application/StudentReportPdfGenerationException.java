package com.galactique.gestionecole.reporting.application;

/** Échec technique de production du PDF : ni une absence de droit, ni une erreur de filtre. */
public class StudentReportPdfGenerationException extends RuntimeException {
	public StudentReportPdfGenerationException(String message, Throwable cause) {
		super(message, cause);
	}
}
