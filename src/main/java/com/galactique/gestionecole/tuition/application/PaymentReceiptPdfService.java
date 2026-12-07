package com.galactique.gestionecole.tuition.application;

import java.time.ZoneId;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository;

@Service
public class PaymentReceiptPdfService {
    private final TuitionApplicationService tuition;
    private final EstablishmentRepository establishments;
    private final AcademicYearRepository years;
    private final PaymentScheduleRepository schedules;
    private final PaymentReceiptPdfRenderer renderer;

    public PaymentReceiptPdfService(TuitionApplicationService tuition, EstablishmentRepository establishments,
        AcademicYearRepository years, PaymentScheduleRepository schedules, PaymentReceiptPdfRenderer renderer) {
        this.tuition = tuition; this.establishments = establishments; this.years = years;
        this.schedules = schedules; this.renderer = renderer;
    }

    @Transactional(readOnly = true)
    public PdfReceipt generate(UUID school, UUID year, UUID payment, EmployeeActor actor) {
        // Reuse the JSON receipt's license, establishment, year and payment access checks first.
        var receipt = tuition.findReceipt(school, year, payment, actor);
        var establishment = establishments.findById(school).orElseThrow(TuitionNotFoundException::new);
        var academicYear = years.findByIdAndEstablishmentId(year, school).orElseThrow(TuitionNotFoundException::new);
        var zone = ZoneId.of(schedules.reminderSettings(school).zoneId());
        var document = new PaymentReceiptDocument(establishment.name(), establishment.code(), academicYear.name(), zone, receipt);
        String number = receipt.payment().receiptNumber().replaceAll("[^A-Za-z0-9._-]", "_");
        return new PdfReceipt("recu-" + number + ".pdf", renderer.render(document));
    }

    public record PdfReceipt(String fileName, byte[] content) { }
}
