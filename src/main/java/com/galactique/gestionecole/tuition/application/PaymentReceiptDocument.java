package com.galactique.gestionecole.tuition.application;

import java.time.ZoneId;

/** Header context plus the persisted financial snapshot, without recalculating balances. */
public record PaymentReceiptDocument(String establishmentName, String establishmentCode,
    String academicYearName, ZoneId zoneId, TuitionApplicationService.Receipt receipt) { }
