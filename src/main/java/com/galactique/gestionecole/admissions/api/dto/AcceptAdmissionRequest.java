package com.galactique.gestionecole.admissions.api.dto;

import jakarta.validation.constraints.NotNull;

/** {@code paymentRequired} : faux pour inviter le parent sans attendre l'encaissement, par exemple sur présentation d'un reçu. */
public record AcceptAdmissionRequest(@NotNull Boolean paymentRequired) { }
