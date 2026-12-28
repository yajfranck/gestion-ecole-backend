package com.galactique.gestionecole.tuition.application;

import java.util.UUID;

/** Un versement vient d'être enregistré pour cet élève, quel que soit le parcours d'encaissement. */
public record StudentPaymentRecorded(UUID establishmentId, UUID studentId) { }
