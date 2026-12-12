package com.galactique.gestionecole.establishments.application;

import java.util.Set;

import com.galactique.gestionecole.establishments.domain.EstablishmentType;

/** Les champs à {@code null} désignent une valeur absente de la requête, donc inchangée. */
public record UpdateEstablishmentCommand(String code, String name, String city, Set<EstablishmentType> types) {
}