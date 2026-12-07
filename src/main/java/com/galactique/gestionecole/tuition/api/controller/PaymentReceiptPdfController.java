package com.galactique.gestionecole.tuition.api.controller;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.tuition.application.PaymentReceiptPdfService;

@RestController
public class PaymentReceiptPdfController {
    private final PaymentReceiptPdfService receipts;
    public PaymentReceiptPdfController(PaymentReceiptPdfService receipts) { this.receipts = receipts; }

    @GetMapping(value = "/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/payments/{paymentId}/receipt/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("hasAuthority('can_payment_receipt_read')")
    public ResponseEntity<byte[]> download(@PathVariable UUID establishmentId, @PathVariable UUID academicYearId,
        @PathVariable UUID paymentId, Authentication authentication) {
        var pdf = receipts.generate(establishmentId, academicYearId, paymentId, new EmployeeActor(authentication.getName()));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(pdf.fileName(), StandardCharsets.UTF_8).build().toString())
            .contentLength(pdf.content().length).body(pdf.content());
    }
}
