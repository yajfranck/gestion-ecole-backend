package com.galactique.gestionecole.certificates.infrastructure.reports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import com.galactique.gestionecole.certificates.application.EnrollmentCertificateDocument;

class JasperEnrollmentCertificatePdfRendererTests {
	private static EnrollmentCertificateDocument document(String name, LocalDate dateOfBirth, String classroom,
		LocalDate issuedOn, String city, boolean issueMentionShown) {
		return new EnrollmentCertificateDocument("École Démonstration", "DEMO", city, "2026-2027", LocalDate.of(2026, 9, 1),
			LocalDate.of(2027, 6, 30), "Élodie", name, "STU-00000001", dateOfBirth,
			com.galactique.gestionecole.students.domain.StudentCivilStatus.UNKNOWN, "Terminale C", null, classroom, issuedOn,
			issueMentionShown, issueMentionShown ? "J.M.N." : null,
			com.galactique.gestionecole.documents.application.DocumentBranding.NONE);
	}

	private static String render(EnrollmentCertificateDocument document, String fileName) throws Exception {
		byte[] pdf = new JasperEnrollmentCertificatePdfRenderer().render(document);
		Files.write(Path.of("target", fileName), pdf);
		var reader = new PdfReader(pdf);
		try {
			assertEquals(1, reader.getNumberOfPages());
			return new PdfTextExtractor(reader).getTextFromPage(1).replaceAll("[\\s\\u00A0]+", " ");
		} finally {
			reader.close();
		}
	}

	@Test
	void certifiesACurrentEnrollment() throws Exception {
		String text = render(document("N'Djamé", LocalDate.of(2009, 3, 1), "Salle C1", LocalDate.of(2026, 12, 12),
			"Yaoundé", true), "enrollment-certificate.pdf");
		for (String expected : new String[] {"École Démonstration", "CERTIFICAT DE SCOLARITÉ", "est régulièrement inscrit(e)",
			"N'Djamé Élodie", "1er mars 2009", "STU-00000001", "Terminale C", "Salle C1", "2026-2027",
			"Fait le 12 décembre 2026 à Yaoundé", "Le chef d’établissement J.M.N."}) {
			assertTrue(text.contains(expected), () -> "Contenu manquant : " + expected + "\n" + text);
		}
		assertFalse(text.contains("(signature et cachet)"), text);
	}

	@Test
	void certifiesAFinishedYearInThePastAndKeepsMissingOrLongDataOnOnePage() throws Exception {
		String text = render(document("Nom ".repeat(25).strip(), null, null, LocalDate.of(2027, 9, 11), "Ville ".repeat(16).strip(), true),
			"enrollment-certificate-long.pdf");
		assertTrue(text.contains("a été régulièrement inscrit(e)"), text);
		assertTrue(text.contains("Non renseignée"), text);
		assertTrue(text.contains("11 septembre 2027"), text);
		assertFalse(text.contains("null"), text);
	}

	@Test
	void omitsTheIssueMentionOnDownloadAndTheCityWhenUnknown() throws Exception {
		String downloaded = render(document("Ngo", null, null, LocalDate.of(2026, 12, 12), "Yaoundé", false),
			"enrollment-certificate-download.pdf");
		assertFalse(downloaded.contains("Fait le"), downloaded);
		assertFalse(downloaded.contains("Yaoundé"), downloaded);
		assertTrue(downloaded.contains("(signature et cachet)"), downloaded);

		String withoutCity = render(document("Ngo", null, null, LocalDate.of(2026, 12, 12), null, true),
			"enrollment-certificate-no-city.pdf");
		assertTrue(withoutCity.contains("Fait le 12 décembre 2026 Le chef"), withoutCity);
	}
}
