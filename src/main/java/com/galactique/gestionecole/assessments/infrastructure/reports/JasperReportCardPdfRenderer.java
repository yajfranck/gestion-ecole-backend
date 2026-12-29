package com.galactique.gestionecole.assessments.infrastructure.reports;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.assessments.application.ReportCardPdfRenderer;
import com.galactique.gestionecole.assessments.domain.ReportCard;
import com.galactique.gestionecole.documents.application.DocumentBranding;
import com.galactique.gestionecole.shared.DisplayGrade;

import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import net.sf.jasperreports.engine.util.JRLoader;
import net.sf.jasperreports.export.SimpleExporterInput;
import net.sf.jasperreports.export.SimpleOutputStreamExporterOutput;
import net.sf.jasperreports.pdf.JRPdfExporter;
import net.sf.jasperreports.pdf.SimplePdfExporterConfiguration;

@Component
public class JasperReportCardPdfRenderer implements ReportCardPdfRenderer {
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	private final JasperReport template;

	public JasperReportCardPdfRenderer() {
		try (var stream = new ClassPathResource("reports/report-card.jasper").getInputStream()) {
			template = (JasperReport) JRLoader.loadObject(stream);
		} catch (IOException | JRException exception) {
			throw new IllegalStateException("Unable to load report card template", exception);
		}
	}

	@Override
	public byte[] render(ReportCard card, String establishmentName, String establishmentCode, DocumentBranding branding) {
		String scale = "/" + DisplayGrade.format(card.scale());
		var parameters = new HashMap<String, Object>();
		parameters.put(JRParameter.REPORT_LOCALE, Locale.FRANCE);
		parameters.put("SchoolName", establishmentName);
		parameters.put("SchoolCode", establishmentCode);
		parameters.put("Title", "BULLETIN DE NOTES — " + card.scopeName());
		parameters.put("AcademicYear", card.academicYearName());
		parameters.put("StudentName", card.lastName() + " " + card.firstName());
		parameters.put("Birth", birth(card));
		parameters.put("StudentNumber", "Matricule : " + card.studentNumber()
			+ (card.nationalStudentNumber() == null ? "" : "  |  Matricule national : " + card.nationalStudentNumber()));
		parameters.put("ClassName", card.className() + " — " + card.classroomName());
		parameters.put("Totals", "Total : " + grade(card.totalPoints()) + " points, coefficients " + grade(card.totalCoefficients()));
		parameters.put("Average", card.average() == null ? "non calculée" : grade(card.average()) + scale);
		parameters.put("Rank", card.rank() == null ? "Non classé(e)" : "Rang : " + rank(card.rank()) + " sur " + card.rankedCount());
		parameters.put("Mention", card.mention() == null ? "" : card.mention());
		parameters.put("ClassStats", "Moyenne de la classe : " + grade(card.classAverage()) + "\n" + "Plus faible : " + grade(card.lowestAverage())
			+ "\n" + "Plus forte : " + grade(card.highestAverage()));
		parameters.put("Absences", "Absences : " + card.unjustifiedAbsences() + " jour(s) non justifié(s), " + card.justifiedAbsences() + " justifié(s).");
		parameters.put("Appreciation", card.appreciation() == null ? "—" : card.appreciation());
		parameters.put("Decision", card.decision() == null ? "" : "Décision : " + card.decision());
		parameters.put("Logo", branding.logo());
		parameters.put("QrCode", branding.qrCode());
		try {
			var output = new ByteArrayOutputStream();
			var exporter = new JRPdfExporter();
			exporter.setExporterInput(new SimpleExporterInput(JasperFillManager.fillReport(template, parameters, new JRMapCollectionDataSource(rows(card)))));
			exporter.setExporterOutput(new SimpleOutputStreamExporterOutput(output));
			var configuration = new SimplePdfExporterConfiguration();
			configuration.setMetadataTitle("Bulletin " + card.studentNumber());
			configuration.setMetadataAuthor(establishmentName);
			configuration.setMetadataCreator("Gestion scolaire");
			exporter.setConfiguration(configuration);
			exporter.exportReport();
			return output.toByteArray();
		} catch (JRException exception) {
			throw new IllegalStateException("Unable to generate report card PDF", exception);
		}
	}

	private static List<Map<String, ?>> rows(ReportCard card) {
		return card.lines().stream().<Map<String, ?>>map(line -> {
			var row = new HashMap<String, Object>();
			row.put("Subject", line.subject());
			row.put("Teacher", line.teacher() == null ? "" : line.teacher());
			row.put("Periods", line.periods().stream().map(period -> grade(period.average())).collect(Collectors.joining(" | ")));
			row.put("Average", grade(line.average()));
			row.put("Coefficient", grade(line.coefficient()));
			row.put("Points", grade(line.points()));
			row.put("Rank", line.rank() == null ? "—" : rank(line.rank()));
			row.put("ClassAverage", grade(line.classAverage()));
			row.put("Range", grade(line.lowest()) + " – " + grade(line.highest()));
			row.put("Mention", line.mention() == null ? "" : line.mention());
			return row;
		}).toList();
	}

	private static String birth(ReportCard card) {
		String birth = card.dateOfBirth() == null ? "Date de naissance non renseignée" : "Naissance : " + DATE.format(card.dateOfBirth());
		String gender = card.gender() == null ? "" : "  |  Sexe : " + ("FEMALE".equals(card.gender()) ? "F" : "M");
		return birth + gender + (card.repeating() == null ? "" : "  |  Redoublant : " + (card.repeating() ? "oui" : "non"));
	}

	private static String rank(int rank) { return rank == 1 ? "1er" : rank + "e"; }

	private static String grade(BigDecimal value) { return DisplayGrade.format(value); }
}
