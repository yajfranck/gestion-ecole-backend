package com.galactique.gestionecole.assessments.application;

import com.galactique.gestionecole.assessments.domain.ReportCard;
import com.galactique.gestionecole.documents.application.DocumentBranding;

public interface ReportCardPdfRenderer {
	byte[] render(ReportCard card, String establishmentName, String establishmentCode, DocumentBranding branding);
}
