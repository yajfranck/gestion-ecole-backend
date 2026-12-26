package com.galactique.gestionecole.remotesessions.api.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import com.galactique.gestionecole.remotesessions.domain.ParticipationStatus;

/** Séance de la classe de l'enfant, complétée par sa participation. */
public record ChildRemoteSessionResponse(@JsonUnwrapped RemoteSessionResponse session, ParticipationStatus participationStatus) {
}
