package com.galactique.gestionecole.reporting.infrastructure.reports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import com.galactique.gestionecole.reporting.application.StudentReportDocument;
import com.galactique.gestionecole.reporting.domain.StudentReport;

class JasperStudentReportPdfRendererTests {
	private static final Instant GENERATED_AT = Instant.parse("2026-12-12T06:45:00Z");

	private static StudentReport.Row row(String number, String first, String last, String status, boolean overdue) {
		var id = UUID.randomUUID();
		return new StudentReport.Row(id, number, first, last, id, "6ème A", id, "Salle 12", "ACTIVE",
			id, id, "Scolarité - Trimestre 1", "Scolarité", "XAF",
			new BigDecimal("120000.00"), new BigDecimal("45000.50"), new BigDecimal("74999.50"),
			new BigDecimal("30000.00"), new BigDecimal("45000.50"), status, overdue);
	}

	private static StudentReportDocument document(List<StudentReport.Row> rows, List<StudentReport.Total> totals) {
		return new StudentReportDocument("École Démonstration", "DEMO", "2026-2027",
			GENERATED_AT, ZoneId.of("Africa/Douala"), "admin-tech",
			rows.isEmpty() ? "Aucune ligne pour ces filtres" : "2 élève(s) — " + rows.size() + " ligne(s)",
			"classe sélectionnée · état UNPAID · depuis le 01/09/2026",
			2, rows, totals);
	}

	private static String textOf(PdfReader reader, int page) throws Exception {
		return new PdfTextExtractor(reader).getTextFromPage(page)
			.replace(' ', ' ').replace(' ', ' ').replaceAll("\\s+", " ");
	}

	@Test
	void rendersAccentedRowsAmountsStatusesAndTotals() throws Exception {
		var rows = List.of(
			row("STU-00000001", "Élodie", "N'Djamé", "PARTIALLY_PAID", true),
			row("STU-00000002", "Awa", "Diallo", "PAID", false));
		var totals = List.of(new StudentReport.Total("XAF",
			new BigDecimal("240000.00"), new BigDecimal("90001.00"), new BigDecimal("149999.00"),
			new BigDecimal("60000.00"), new BigDecimal("90001.00")));

		byte[] pdf = new JasperStudentReportPdfRenderer().render(document(rows, totals));
		var reader = new PdfReader(pdf);
		try {
			String text = textOf(reader, 1);
			for (String expected : new String[] {
				"École Démonstration", "RAPPORT ÉLÈVES", "DEMO", "2026-2027", "admin-tech",
				// Le fuseau de l'établissement, pas UTC : 06:45 UTC = 07:45 à Douala.
				"12/12/2026 07:45", "Africa/Douala",
				"classe sélectionnée", "2 élève(s)",
				"STU-00000001", "Élodie", "N'Djamé", "Awa", "Diallo",
				"6ème A", "Salle 12", "Scolarité", "FCFA",
				"120 000", "45 000,50", "74 999,50",
				"Partiel", "Payé", "Oui",
				"TOTAUX PAR DEVISE", "240 000", "149 999" }) {
				assertTrue(text.contains(expected), () -> "Contenu manquant : " + expected + "\n" + text);
			}
			assertFalse(text.contains("000,00"), () -> "Décimales inutiles\n" + text);
			assertFalse(text.contains("XAF"), () -> "Code de devise brut imprimé\n" + text);
			// Les codes bruts ne doivent pas fuiter dans un document destiné à être lu.
			assertFalse(text.contains("PARTIALLY_PAID"), () -> "Code d'état brut imprimé\n" + text);
		} finally {
			reader.close();
		}
		Files.write(Path.of("target/student-report-preview.pdf"), pdf);
	}

	@Test
	void repeatsColumnHeadersOnEveryPageOfALongReport() throws Exception {
		var rows = new ArrayList<StudentReport.Row>();
		for (int index = 1; index <= 120; index++) {
			rows.add(row(String.format("STU-%08d", index), "Prénom" + index, "Nom" + index, "UNPAID", false));
		}

		byte[] pdf = new JasperStudentReportPdfRenderer().render(document(rows, List.of()));
		var reader = new PdfReader(pdf);
		try {
			assertTrue(reader.getNumberOfPages() > 1,
				"120 lignes doivent déborder sur plusieurs pages ; pages : " + reader.getNumberOfPages());
			// Sans en-tête répété, les pages suivantes seraient des colonnes de chiffres anonymes.
			String secondPage = textOf(reader, 2);
			for (String expected : new String[] { "Matricule", "Élève", "Facturé", "Restant", "Retard" }) {
				assertTrue(secondPage.contains(expected),
					() -> "En-tête de colonne absent en page 2 : " + expected + "\n" + secondPage);
			}
			// Le titre ne se répète pas : il n'appartient qu'à la première page.
			assertFalse(secondPage.contains("RAPPORT ÉLÈVES"), () -> "Titre répété en page 2\n" + secondPage);
			assertTrue(textOf(reader, 1).contains("STU-00000001"));
		} finally {
			reader.close();
		}
		Files.write(Path.of("target/student-report-long-preview.pdf"), pdf);
	}

	@Test
	void rendersAnEmptyReportWithoutFailing() throws Exception {
		byte[] pdf = new JasperStudentReportPdfRenderer().render(document(List.of(), List.of()));
		var reader = new PdfReader(pdf);
		try {
			assertEquals(1, reader.getNumberOfPages());
			String text = textOf(reader, 1);
			assertTrue(text.contains("Aucune ligne pour ces filtres"), () -> text);
			assertTrue(text.contains("Aucun montant à totaliser"), () -> text);
		} finally {
			reader.close();
		}
	}

	@Test
	void printsAnUnknownStatusCodeAsIsRatherThanDroppingIt() throws Exception {
		var rows = List.of(row("STU-00000003", "Koffi", "Mensah", "ETAT_INCONNU", false));

		byte[] pdf = new JasperStudentReportPdfRenderer().render(document(rows, List.of()));
		var reader = new PdfReader(pdf);
		try {
			// Un état ajouté plus tard sans libellé doit rester visible, pas disparaître.
			String text = textOf(reader, 1);
			assertTrue(text.contains("ETAT_INCONNU"), () -> text);
		} finally {
			reader.close();
		}
	}
}
