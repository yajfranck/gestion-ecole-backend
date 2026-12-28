package com.galactique.gestionecole.tuition.application;

public class PaymentChangePendingException extends RuntimeException {
    public PaymentChangePendingException() { super("Une demande est déjà en attente de validation pour cette opération."); }
}
