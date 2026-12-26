package com.galactique.gestionecole.remotesessions.domain;

/** @param participation null tant que l'enseignant n'a rien saisi pour cet enfant */
public record ChildRemoteSession(RemoteSession session, ParticipationStatus participation) {
}
