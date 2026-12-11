package com.galactique.gestionecole.tuition.infrastructure.reports;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import net.sf.jasperreports.engine.JREmptyDataSource;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.pdf.JRPdfExporter;
import net.sf.jasperreports.engine.util.JRLoader;
import net.sf.jasperreports.export.SimpleExporterInput;
import net.sf.jasperreports.export.SimpleOutputStreamExporterOutput;
import net.sf.jasperreports.pdf.SimplePdfExporterConfiguration;
import com.galactique.gestionecole.tuition.application.PaymentReceiptDocument;
import com.galactique.gestionecole.tuition.application.PaymentReceiptPdfRenderer;
import com.galactique.gestionecole.tuition.application.ReceiptGenerationException;

@Component
public class JasperPaymentReceiptPdfRenderer implements PaymentReceiptPdfRenderer {
    private static final Logger LOG = LoggerFactory.getLogger(JasperPaymentReceiptPdfRenderer.class);
    private final JasperReport template;

    public JasperPaymentReceiptPdfRenderer() {
        try (var stream = new ClassPathResource("reports/payment-receipt.jasper").getInputStream()) {
            template = (JasperReport) JRLoader.loadObject(stream);
        } catch (IOException | JRException exception) {
            throw new ReceiptGenerationException("Unable to load payment receipt template", exception);
        }
    }

    @Override public byte[] render(PaymentReceiptDocument document) {
        var receipt = document.receipt();
        var payment = receipt.payment();
        var charge = receipt.charge();
        var parameters = new HashMap<String, Object>();
        parameters.put(JRParameter.REPORT_LOCALE, Locale.FRANCE);
        parameters.put("SchoolName", document.establishmentName());
        parameters.put("SchoolCode", document.establishmentCode());
        parameters.put("AcademicYear", document.academicYearName());
        parameters.put("ReceiptNumber", payment.receiptNumber());
        parameters.put("StudentName", charge.studentFirstName() + " " + charge.studentLastName());
        parameters.put("StudentNumber", charge.studentNumber());
        parameters.put("FeeName", charge.name());
        parameters.put("ReceivedAt", DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(document.zoneId()).format(payment.receivedAt()) + " (" + document.zoneId() + ")");
        parameters.put("PaymentMethod", payment.paymentMethodName() + (payment.description()==null?"":" — " + payment.description()));
        parameters.put("Reference", payment.reference() == null || payment.reference().isBlank() ? "Non renseignée" : payment.reference());
        parameters.put("RecordedBy", payment.recordedBy());
        parameters.put("AmountPaid", money(payment.amount(), payment.currency()));
        parameters.put("ChargeAmount", money(payment.chargeAmountAtPayment(), payment.currency()));
        parameters.put("Balance", money(receipt.balanceAfterPayment(), payment.currency()));
        parameters.put("DueDate", DateTimeFormatter.ofPattern("dd/MM/yyyy").format(charge.dueDate()));
        try {
            var print = JasperFillManager.fillReport(template, parameters, new JREmptyDataSource(1));
            var output = new ByteArrayOutputStream();
            var exporter = new JRPdfExporter();
            exporter.setExporterInput(new SimpleExporterInput(print));
            exporter.setExporterOutput(new SimpleOutputStreamExporterOutput(output));
            var config = new SimplePdfExporterConfiguration();
            config.setMetadataTitle("Reçu " + payment.receiptNumber());
            config.setMetadataAuthor(document.establishmentName());
            config.setMetadataCreator("Gestion scolaire");
            exporter.setConfiguration(config);
            exporter.exportReport();
            return output.toByteArray();
        } catch (JRException exception) {
            LOG.error("Unable to generate payment receipt PDF", exception);
            throw new ReceiptGenerationException("Unable to generate payment receipt PDF", exception);
        }
    }

    private static String money(BigDecimal amount, String currency) {
        var format = NumberFormat.getNumberInstance(Locale.FRANCE);
        format.setMinimumFractionDigits(2);
        format.setMaximumFractionDigits(2);
        return format.format(amount) + " " + currency;
    }
}
