package com.galactique.gestionecole.tuition.application;

public interface PaymentReceiptPdfRenderer {
    byte[] render(PaymentReceiptDocument document);
}
