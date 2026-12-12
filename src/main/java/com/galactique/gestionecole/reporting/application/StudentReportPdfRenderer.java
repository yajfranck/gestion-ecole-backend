package com.galactique.gestionecole.reporting.application;

/** Port de rendu du rapport élèves ; l'implémentation Jasper vit dans infrastructure. */
public interface StudentReportPdfRenderer {
	byte[] render(StudentReportDocument document);
}
