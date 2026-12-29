package com.galactique.gestionecole.certificates.infrastructure.reports;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.certificates.application.EnrollmentCertificateDocument;
import com.galactique.gestionecole.certificates.application.EnrollmentCertificateGenerationException;
import com.galactique.gestionecole.certificates.application.EnrollmentCertificatePdfRenderer;
import com.galactique.gestionecole.students.domain.StudentGender;

import net.sf.jasperreports.engine.JREmptyDataSource;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.util.JRLoader;
import net.sf.jasperreports.export.SimpleExporterInput;
import net.sf.jasperreports.export.SimpleOutputStreamExporterOutput;
import net.sf.jasperreports.pdf.JRPdfExporter;
import net.sf.jasperreports.pdf.SimplePdfExporterConfiguration;

@Component
public class JasperEnrollmentCertificatePdfRenderer implements EnrollmentCertificatePdfRenderer {
	private static final Logger logger = LoggerFactory.getLogger(JasperEnrollmentCertificatePdfRenderer.class);
	private static final DateTimeFormatter LONG_DATE = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.FRANCE);
	private static final String UNKNOWN = "Non renseignée";

	private final JasperReport template;

	public JasperEnrollmentCertificatePdfRenderer() {
		try (var stream = new ClassPathResource("reports/enrollment-certificate.jasper").getInputStream()) {
			template = (JasperReport) JRLoader.loadObject(stream);
		} catch (IOException | JRException exception) {
			throw new EnrollmentCertificateGenerationException("Unable to load enrollment certificate template", exception);
		}
	}

	@Override
	public byte[] render(EnrollmentCertificateDocument document) {
		var parameters = new HashMap<String, Object>();
		parameters.put(JRParameter.REPORT_LOCALE, Locale.FRANCE);
		parameters.put("SchoolName", document.establishmentName());
		parameters.put("SchoolCode", document.establishmentCode());
		parameters.put("Statement", "Le chef de l’établissement " + document.establishmentName()
			+ " certifie que l’élève désigné(e) ci-dessous " + (document.yearIsOver() ? "a été" : "est")
			+ " régulièrement inscrit(e) dans l’établissement pour l’année scolaire " + document.academicYearName() + ".");
		parameters.put("StudentName", document.studentLastName() + " " + document.studentFirstName());
		parameters.put("DateOfBirth", birth(document));
		parameters.put("StudentNumber", document.civilStatus().nationalStudentNumber() == null ? document.studentNumber()
			: document.studentNumber() + " — Matricule national : " + document.civilStatus().nationalStudentNumber());
		parameters.put("ClassName", Boolean.TRUE.equals(document.repeating()) ? document.className() + " (redoublant(e))"
			: document.className());
		parameters.put("ClassroomName", document.classroomName() == null ? UNKNOWN : document.classroomName());
		parameters.put("AcademicYear", document.academicYearName() + " (du " + date(document.yearStartsOn()) + " au "
			+ date(document.yearEndsOn()) + ")");
		parameters.put("IssueMention", issueMention(document));
		parameters.put("SignatureHint", document.signatureInitials() == null ? "(signature et cachet)" : "");
		parameters.put("SignatureInitials", document.signatureInitials() == null ? "" : document.signatureInitials());
		parameters.put("Logo", document.branding().logo());
		parameters.put("QrCode", document.branding().qrCode());
		try {
			var output = new ByteArrayOutputStream();
			var exporter = new JRPdfExporter();
			exporter.setExporterInput(new SimpleExporterInput(
				JasperFillManager.fillReport(template, parameters, new JREmptyDataSource(1))));
			exporter.setExporterOutput(new SimpleOutputStreamExporterOutput(output));
			var configuration = new SimplePdfExporterConfiguration();
			configuration.setMetadataTitle("Certificat de scolarité " + document.studentNumber());
			configuration.setMetadataAuthor(document.establishmentName());
			configuration.setMetadataCreator("Gestion scolaire");
			exporter.setConfiguration(configuration);
			exporter.exportReport();
			return output.toByteArray();
		} catch (JRException exception) {
			logger.error("Unable to generate enrollment certificate PDF", exception);
			throw new EnrollmentCertificateGenerationException("Unable to generate enrollment certificate PDF", exception);
		}
	}

	/** « 1er mars 2009 à Douala, sexe féminin » ; seules les données connues sont imprimées. */
	private static String birth(EnrollmentCertificateDocument document) {
		var civil = document.civilStatus();
		String birth = document.dateOfBirth() == null ? UNKNOWN : date(document.dateOfBirth());
		if (civil.placeOfBirth() != null) {
			birth += " à " + civil.placeOfBirth();
		}
		return civil.gender() == null ? birth
			: birth + ", sexe " + (civil.gender() == StudentGender.FEMALE ? "féminin" : "masculin");
	}

	private static String issueMention(EnrollmentCertificateDocument document) {
		if (!document.issueMentionShown()) {
			return "";
		}
		String mention = "Fait le " + date(document.issuedOn());
		return document.establishmentCity() == null ? mention : mention + " à " + document.establishmentCity();
	}

	private static String date(LocalDate date) {
		return date.getDayOfMonth() == 1 ? "1er " + LONG_DATE.format(date).substring(2) : LONG_DATE.format(date);
	}
}
