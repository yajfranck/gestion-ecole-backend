package com.galactique.gestionecole.tuition.application;

public class PaymentChangeSelfApprovalException extends RuntimeException {
    public PaymentChangeSelfApprovalException() { super("Une demande doit être validée par une autre personne que son auteur."); }
}
