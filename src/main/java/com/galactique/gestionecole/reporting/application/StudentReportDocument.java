package com.galactique.gestionecole.reporting.application;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import com.galactique.gestionecole.reporting.domain.StudentReport;

/**
 * Contexte d'en-tête et instantané du rapport, tel qu'il sera imprimé.
 *
 * <p>Les lignes et les totaux sont transmis déjà figés : le rendu ne recalcule
 * aucun solde, exactement comme le reçu de paiement. Les totaux proviennent des
 * lignes imprimées, si bien que le document reste cohérent avec lui-même.
 *
 * <p>Le formatage des montants et des dates appartient au moteur de rendu, pour
 * suivre la convention de {@code JasperPaymentReceiptPdfRenderer}.
 */
public record StudentReportDocument(
	String establishmentName,
	String establishmentCode,
	String academicYearName,
	Instant generatedAt,
	ZoneId zoneId,
	String generatedBy,
	String scopeText,
	String filtersText,
	long studentCount,
	List<StudentReport.Row> rows,
	List<StudentReport.Total> totals) {
}
