package com.galactique.gestionecole.tuition.application;

import java.time.ZoneId;

import com.galactique.gestionecole.documents.application.DocumentBranding;

/** Header context plus the persisted financial snapshot, without recalculating balances. */
public record PaymentReceiptDocument(String establishmentName, String establishmentCode,
    String academicYearName, ZoneId zoneId, TuitionApplicationService.Receipt receipt, DocumentBranding branding) { }
