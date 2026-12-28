package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;

/** Le modèle de paiement refuse l'opération, ou la soumet à une dérogation. */
public class PaymentRuleException extends RuntimeException {
    private final String code;
    private final BigDecimal expectedAmount;
    private final BigDecimal discountAmount;
    private final String currency;
    private PaymentRuleException(String code,String message,BigDecimal expectedAmount,BigDecimal discountAmount,String currency) {
        super(message);this.code=code;this.expectedAmount=expectedAmount;this.discountAmount=discountAmount;this.currency=currency;
    }
    public static PaymentRuleException partialPaymentRefused(BigDecimal expected,String currency) {
        return new PaymentRuleException("PARTIAL_PAYMENT_REFUSED","Le modèle de paiement n'accepte pas un versement inférieur au montant attendu.",expected,null,currency);
    }
    public static PaymentRuleException derogationRequired(BigDecimal expected,String currency) {
        return new PaymentRuleException("PAYMENT_DEROGATION_REQUIRED","Un versement inférieur au montant attendu exige une dérogation motivée.",expected,null,currency);
    }
    public static PaymentRuleException discountDerogationRequired(BigDecimal discount,String currency) {
        return new PaymentRuleException("DISCOUNT_DEROGATION_REQUIRED","La remise proposée par le modèle exige une dérogation motivée.",null,discount,currency);
    }
    public static PaymentRuleException installmentOrderDerogationRequired() {
        return new PaymentRuleException("INSTALLMENT_ORDER_DEROGATION_REQUIRED","Régler une tranche alors qu'une tranche précédente n'est pas soldée exige une dérogation motivée.",null,null,null);
    }
    public static PaymentRuleException enrollmentRequired() {
        return new PaymentRuleException("ENROLLMENT_REQUIRED","L'élève doit être inscrit pour cette année avant d'encaisser ce type de frais.",null,null,null);
    }
    public String code() { return code; }
    public BigDecimal expectedAmount() { return expectedAmount; }
    public BigDecimal discountAmount() { return discountAmount; }
    public String currency() { return currency; }
}
