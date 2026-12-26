package com.galactique.gestionecole.reporting.infrastructure.reports;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.reporting.application.StudentReportDocument;
import com.galactique.gestionecole.reporting.application.StudentReportPdfGenerationException;
import com.galactique.gestionecole.reporting.application.StudentReportPdfRenderer;
import com.galactique.gestionecole.reporting.domain.StudentReport;
import com.galactique.gestionecole.shared.DisplayMoney;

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
public class JasperStudentReportPdfRenderer implements StudentReportPdfRenderer {
	private static final Logger LOG = LoggerFactory.getLogger(JasperStudentReportPdfRenderer.class);
	private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

	/**
	 * Libellés des états renvoyés par le rapport. Un code inconnu est imprimé tel
	 * quel : mieux vaut une valeur brute qu'une donnée silencieusement effacée.
	 */
	private static final Map<String, String> STATUS_LABELS = Map.of(
		"UNPAID", "Impayé",
		"PARTIALLY_PAID", "Partiel",
		"PAID", "Payé",
		"OVERDUE", "En retard",
		"NO_FEES", "Aucun frais");

	private final JasperReport template;

	public JasperStudentReportPdfRenderer() {
		// Le .jasper est produit par jasperreports-maven-plugin pendant « compile »
		// depuis src/main/resources/reports ; il est donc embarqué dans le JAR.
		try (var stream = new ClassPathResource("reports/student-report.jasper").getInputStream()) {
			template = (JasperReport) JRLoader.loadObject(stream);
		} catch (IOException | JRException exception) {
			throw new StudentReportPdfGenerationException("Unable to load student report template", exception);
		}
	}

	@Override
	public byte[] render(StudentReportDocument document) {
		var parameters = new HashMap<String, Object>();
		parameters.put(JRParameter.REPORT_LOCALE, Locale.FRANCE);
		parameters.put("SchoolName", document.establishmentName());
		parameters.put("SchoolCode", document.establishmentCode());
		parameters.put("AcademicYear", document.academicYearName());
		parameters.put("GeneratedAt", TIMESTAMP.withZone(document.zoneId()).format(document.generatedAt())
			+ " (" + document.zoneId() + ")");
		parameters.put("GeneratedBy", document.generatedBy());
		parameters.put("ScopeText", document.scopeText());
		parameters.put("FiltersText", document.filtersText());
		parameters.put("TotalsText", totalsText(document.totals()));

		try {
			var print = JasperFillManager.fillReport(template, parameters, dataSource(document.rows()));
			var output = new ByteArrayOutputStream();
			var exporter = new JRPdfExporter();
			exporter.setExporterInput(new SimpleExporterInput(print));
			exporter.setExporterOutput(new SimpleOutputStreamExporterOutput(output));
			var config = new SimplePdfExporterConfiguration();
			config.setMetadataTitle("Rapport élèves " + document.academicYearName());
			config.setMetadataAuthor(document.establishmentName());
			config.setMetadataCreator("Gestion scolaire");
			exporter.setConfiguration(config);
			exporter.exportReport();
			return output.toByteArray();
		} catch (JRException exception) {
			LOG.error("Unable to generate student report PDF", exception);
			throw new StudentReportPdfGenerationException("Unable to generate student report PDF", exception);
		}
	}

	/**
	 * Une source de données de cartes, et non de beans : les records n'exposent pas
	 * d'accesseurs {@code getX()}, que JRBeanCollectionDataSource exige.
	 */
	private static JRMapCollectionDataSource dataSource(List<StudentReport.Row> rows) {
		var records = new ArrayList<Map<String, ?>>(rows.size());
		for (var row : rows) {
			var cells = new LinkedHashMap<String, Object>();
			cells.put("studentNumber", text(row.studentNumber()));
			cells.put("studentName", (text(row.firstName()) + " " + text(row.lastName())).trim());
			cells.put("className", text(row.className()));
			cells.put("classroomName", text(row.classroomName()));
			cells.put("feeTypeName", text(row.feeTypeName()));
			cells.put("feeName", text(row.feeName()));
			cells.put("currency", DisplayMoney.currency(row.currency()));
			cells.put("amount", money(row.amount(), row.currency()));
			cells.put("paid", money(row.paid(), row.currency()));
			cells.put("remaining", money(row.remaining(), row.currency()));
			cells.put("currentlyDue", money(row.currentlyDue(), row.currency()));
			cells.put("filteredPaid", money(row.filteredPaid(), row.currency()));
			cells.put("paymentStatus", status(row.paymentStatus()));
			cells.put("overdue", row.overdue() ? "Oui" : "—");
			records.add(cells);
		}
		return new JRMapCollectionDataSource(records);
	}

	/** Totaux alignés par espaces ; le gabarit les rend en DejaVu Sans Mono. */
	private static String totalsText(List<StudentReport.Total> totals) {
		if (totals == null || totals.isEmpty()) {
			return "Aucun montant à totaliser.";
		}
		var lines = new ArrayList<String>(totals.size() + 1);
		lines.add(String.format("%-6s %16s %16s %16s %16s %16s",
			"Devise", "Facturé", "Payé", "Restant", "Exigible", "Payé filtré"));
		for (var total : totals) {
			lines.add(String.format("%-6s %16s %16s %16s %16s %16s",
				DisplayMoney.currency(total.currency()), money(total.amount(), total.currency()), money(total.paid(), total.currency()),
				money(total.remaining(), total.currency()), money(total.currentlyDue(), total.currency()), money(total.filteredPaid(), total.currency())));
		}
		return String.join("\n", lines);
	}

	private static String text(String value) {
		return value == null ? "" : value;
	}

	private static String status(String code) {
		if (code == null) {
			return "";
		}
		return STATUS_LABELS.getOrDefault(code, code);
	}

	private static String money(BigDecimal amount, String currency) {
		return amount == null ? "—" : DisplayMoney.number(amount, currency);
	}
}
