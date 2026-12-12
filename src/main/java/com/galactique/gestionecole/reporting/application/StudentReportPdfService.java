package com.galactique.gestionecole.reporting.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.reporting.domain.StudentReport;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.tuition.application.TuitionNotFoundException;

/** Assemble le rapport élèves en PDF, sur le modèle de {@code PaymentReceiptPdfService}. */
@Service
public class StudentReportPdfService {
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	private final StudentReportService reports;
	private final EstablishmentRepository establishments;
	private final AcademicYearRepository years;
	private final StudentReportPdfRenderer renderer;
	private final Clock clock;

	public StudentReportPdfService(StudentReportService reports, EstablishmentRepository establishments,
		AcademicYearRepository years, StudentReportPdfRenderer renderer, Clock clock) {
		this.reports = reports;
		this.establishments = establishments;
		this.years = years;
		this.renderer = renderer;
		this.clock = clock;
	}

	/**
	 * Volontairement sans {@code @Transactional} : {@code exportRows} porte déjà
	 * {@code REPEATABLE_READ}, et une transaction englobante absorberait sa requête
	 * avec sa propre isolation — Spring ignore l'isolation demandée par une
	 * transaction qui rejoint une transaction existante en propagation REQUIRED.
	 * L'instantané du rapport perdrait donc la garantie qu'il réclame.
	 */
	public PdfReport generate(UUID school, UUID year, StudentReport.Filter filter, EmployeeActor actor) {
		// Réutilise les contrôles d'établissement, d'année, de licence, de filtres
		// et le plafond de 10 000 lignes de l'export CSV.
		var export = reports.exportRows(school, year, filter, actor);
		var establishment = establishments.findById(school).orElseThrow(TuitionNotFoundException::new);
		var academicYear = years.findByIdAndEstablishmentId(year, school).orElseThrow(TuitionNotFoundException::new);

		long students = studentCount(export.rows());
		var document = new StudentReportDocument(
			establishment.name(), establishment.code(), academicYear.name(),
			clock.instant(), export.zoneId(), actor.username(),
			scope(students, export.rows().size()), describe(filter),
			students, export.rows(), totals(export.rows()));

		return new PdfReport(fileName(establishment.code(), academicYear.name()), renderer.render(document));
	}

	private static String scope(long students, int lines) {
		return lines == 0 ? "Aucune ligne pour ces filtres" : students + " élève(s) — " + lines + " ligne(s)";
	}

	/** Nombre d'élèves distincts, comme le {@code COUNT(DISTINCT student_id)} de la page. */
	private static long studentCount(List<StudentReport.Row> rows) {
		var students = new LinkedHashSet<UUID>();
		for (var row : rows) {
			if (row.studentId() != null) {
				students.add(row.studentId());
			}
		}
		return students.size();
	}

	/**
	 * Totaux par devise agrégés depuis les lignes imprimées. Même agrégation que la
	 * requête de la page — {@code SUM(...) GROUP BY currency ORDER BY currency}, les
	 * lignes sans devise écartées — si bien que le PDF, le JSON et le CSV concordent.
	 */
	private static List<StudentReport.Total> totals(List<StudentReport.Row> rows) {
		var sums = new TreeMap<String, BigDecimal[]>();
		for (var row : rows) {
			if (row.currency() == null) {
				continue;
			}
			var accumulator = sums.computeIfAbsent(row.currency(), currency -> new BigDecimal[] {
				BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO });
			accumulator[0] = add(accumulator[0], row.amount());
			accumulator[1] = add(accumulator[1], row.paid());
			accumulator[2] = add(accumulator[2], row.remaining());
			accumulator[3] = add(accumulator[3], row.currentlyDue());
			accumulator[4] = add(accumulator[4], row.filteredPaid());
		}
		var totals = new ArrayList<StudentReport.Total>(sums.size());
		sums.forEach((currency, sum) -> totals.add(
			new StudentReport.Total(currency, sum[0], sum[1], sum[2], sum[3], sum[4])));
		return List.copyOf(totals);
	}

	private static BigDecimal add(BigDecimal accumulator, BigDecimal value) {
		return value == null ? accumulator : accumulator.add(value);
	}

	/** Décrit les filtres appliqués : un rapport imprimé doit dire ce qu'il montre. */
	private String describe(StudentReport.Filter filter) {
		var parts = new ArrayList<String>();
		// Les filtres par identifiant ne sont pas résolus en libellé ici ; les
		// colonnes du tableau portent déjà la classe, la salle et le frais retenus.
		if (filter.schoolClassId() != null) {
			parts.add("classe sélectionnée");
		}
		if (filter.classroomId() != null) {
			parts.add("salle sélectionnée");
		}
		if (filter.studentId() != null) {
			parts.add("élève sélectionné");
		}
		if (filter.feeTypeId() != null) {
			parts.add("type de frais sélectionné");
		}
		if (filter.feeId() != null) {
			parts.add("frais sélectionné");
		}
		if (filter.paymentMethodCode() != null) {
			parts.add("moyen " + filter.paymentMethodCode());
		}
		if (filter.paymentReason() != null) {
			parts.add("motif « " + filter.paymentReason() + " »");
		}
		if (filter.search() != null) {
			parts.add("recherche « " + filter.search() + " »");
		}
		if (filter.paymentStatus() != null) {
			parts.add("état " + filter.paymentStatus());
		}
		if (filter.from() != null) {
			parts.add("depuis le " + DAY.format(filter.from()));
		}
		if (filter.to() != null) {
			parts.add("jusqu'au " + DAY.format(filter.to()));
		}
		return parts.isEmpty() ? "Aucun filtre : toutes les lignes de l'année" : String.join(" · ", parts);
	}

	private static String fileName(String establishmentCode, String academicYearName) {
		return "rapport-eleves-" + slug(establishmentCode) + "-" + slug(academicYearName) + ".pdf";
	}

	private static String slug(String value) {
		return value == null ? "sans-nom" : value.replaceAll("[^A-Za-z0-9._-]", "_");
	}

	public record PdfReport(String fileName, byte[] content) { }
}
