package com.galactique.gestionecole.admissions.api.dto;

/** {@code guardianName} : parent qui sera invité après le règlement, absent si aucune demande n'attend. */
public record PendingAdmissionResponse(boolean awaitingPayment, String guardianName) { }
