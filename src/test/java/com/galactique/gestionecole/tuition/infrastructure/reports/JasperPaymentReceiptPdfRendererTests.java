package com.galactique.gestionecole.tuition.infrastructure.reports;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import com.galactique.gestionecole.tuition.application.PaymentReceiptDocument;
import com.galactique.gestionecole.tuition.application.TuitionApplicationService.Receipt;
import com.galactique.gestionecole.tuition.domain.StudentFeeCharge;
import com.galactique.gestionecole.tuition.domain.TuitionPayment;

class JasperPaymentReceiptPdfRendererTests {
    private static PaymentReceiptDocument document(boolean longText) { return document(longText, "0"); }
    private static PaymentReceiptDocument document(boolean longText, String reversed) {
        var id = UUID.fromString("00000000-0000-0000-0000-000000000001");
        var receivedAt = Instant.parse("2026-12-05T10:15:00Z");
        var payment = new TuitionPayment(id, id, id, id, "REC-DEMO-2026-000001", new BigDecimal("30000.00"), "XAF", "CASH", "Espèces",
            longText ? "Référence ".repeat(12) : "ESP-001", receivedAt, "admin-tech", new BigDecimal("100000.00"), new BigDecimal("70000.00"));
        var charge = new StudentFeeCharge(id, id, id, id, id, "STU-00000001", longText ? "Élodie ".repeat(14) : "Élodie",
            longText ? "N'DJAM ".repeat(14) : "N'DJAM", longText ? "Scolarité ".repeat(12) : "Scolarité - Trimestre 1",
            new BigDecimal("999999.00"), "XAF", LocalDate.of(2027, 1, 16), receivedAt);
        return new PaymentReceiptDocument(longText ? "École Démonstration ".repeat(10) : "École Démonstration", "DEMO", "2026-2027", ZoneId.of("Africa/Douala"),
            new Receipt(payment, charge, payment.balanceAfterPayment(), new BigDecimal(reversed)),
            com.galactique.gestionecole.documents.application.DocumentBranding.NONE);
    }

    @Test void rendersAnAccentedReceiptWithPersistedBalancesAndSchoolTimeZone() throws Exception {
        byte[] pdf = new JasperPaymentReceiptPdfRenderer().render(document(false));
        var reader = new PdfReader(pdf);
        try {
            assertEquals(1, reader.getNumberOfPages());
            String text = new PdfTextExtractor(reader).getTextFromPage(1).replace('\u202f', ' ').replace('\u00a0', ' ').replaceAll("\\s+", " ");
            for (String expected : new String[]{"École Démonstration", "Élodie", "Scolarité", "Espèces", "REC-DEMO-2026-000001",
                "30 000 FCFA", "100 000 FCFA", "70 000 FCFA", "05/12/2026 11:15", "ESP-001"}) {
                assertTrue(text.contains(expected), () -> "Missing receipt content: " + expected + "\n" + text);
            }
            assertFalse(text.contains("999 999"), "Never recalculate the receipt from the current charge");
        } finally { reader.close(); }
        Files.write(Path.of("target/payment-receipt-preview.pdf"), pdf);
    }

    @Test void keepsLongSchoolStudentAndFeeNamesOnOnePage() throws Exception {
        byte[] pdf = new JasperPaymentReceiptPdfRenderer().render(document(true));
        var reader = new PdfReader(pdf);
        try {
            assertEquals(1, reader.getNumberOfPages());
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertTrue(text.contains("Solde après ce paiement"));
            assertTrue(text.contains("admin-tech"));
        } finally { reader.close(); }
        Files.write(Path.of("target/payment-receipt-long-preview.pdf"), pdf);
    }

    @Test void aReversedPaymentIsClearlyMarked() throws Exception {
        for (var expected : java.util.Map.of("30000.00", "ANNULÉ OU REMBOURSÉ EN TOTALITÉ", "10000.00", "Remboursé en partie : 10 000 FCFA", "0", "REC-DEMO").entrySet()) {
            byte[] pdf = new JasperPaymentReceiptPdfRenderer().render(document(false, expected.getKey()));
            var reader = new PdfReader(pdf);
            try {
                assertEquals(1, reader.getNumberOfPages());
                String text = new PdfTextExtractor(reader).getTextFromPage(1).replace('\u202f', ' ').replace('\u00a0', ' ').replaceAll("\\s+", " ");
                assertTrue(text.contains(expected.getValue()), text);
                assertTrue(text.contains("30 000 FCFA"), text);
                if (expected.getKey().equals("0")) { assertFalse(text.toLowerCase().contains("rembours"), text); }
            } finally { reader.close(); }
            if (expected.getKey().equals("10000.00")) { Files.write(Path.of("target/payment-receipt-reversed-preview.pdf"), pdf); }
        }
    }
}
