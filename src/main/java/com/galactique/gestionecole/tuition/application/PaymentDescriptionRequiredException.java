package com.galactique.gestionecole.tuition.application;

public class PaymentDescriptionRequiredException extends RuntimeException {
    public PaymentDescriptionRequiredException() { super("Une description de 1 à 500 caractères est obligatoire pour le moyen de paiement Autre."); }
}
