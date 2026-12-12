package com.galactique.gestionecole.tuition.application;

/** Plusieurs frais distincts partagent le type « Autres » : leur objet doit être précisé. */
public class FeeDescriptionRequiredException extends RuntimeException {
    public FeeDescriptionRequiredException() { super("Une description de 1 à 500 caractères est obligatoire pour un frais de type Autres."); }
}
