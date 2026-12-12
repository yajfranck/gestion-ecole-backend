package com.galactique.gestionecole.tuition.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Immutable, versioned financial rules. Money values are never represented as floating point. */
public record PaymentPlanTerms(Mode mode, ChargeMode chargeMode, Value deposit, DateRule depositDate,
    Boolean depositRequired, Value minimumAtEnrollment, BigDecimal maximumDeferred,
    Boolean deferralApprovalRequired, Boolean fullPaymentBeforeConfirmation,
    List<Item> installments, Periodicity periodicity, LocalDate startsOn, LocalDate endsOn,
    Integer installmentCount, Integer paymentDay, Integer graceDays,
    PartialPaymentPolicy partialPaymentPolicy, DiscountOffer discountOffer) {
    public PaymentPlanTerms(Mode mode, ChargeMode chargeMode, Value deposit, DateRule depositDate,
        Boolean depositRequired, Value minimumAtEnrollment, BigDecimal maximumDeferred,
        Boolean deferralApprovalRequired, Boolean fullPaymentBeforeConfirmation,
        List<Item> installments, Periodicity periodicity, LocalDate startsOn, LocalDate endsOn,
        Integer installmentCount, Integer paymentDay, Integer graceDays) {
        this(mode, chargeMode, deposit, depositDate, depositRequired, minimumAtEnrollment, maximumDeferred,
            deferralApprovalRequired, fullPaymentBeforeConfirmation, installments, periodicity, startsOn, endsOn,
            installmentCount, paymentDay, graceDays, null, null);
    }
    public PaymentPlanTerms {
        installments = installments == null ? List.of() : List.copyOf(installments);
        depositRequired = Boolean.TRUE.equals(depositRequired);
        deferralApprovalRequired = Boolean.TRUE.equals(deferralApprovalRequired);
        fullPaymentBeforeConfirmation = fullPaymentBeforeConfirmation == null ? mode == Mode.FULL : fullPaymentBeforeConfirmation;
        graceDays = graceDays == null ? 0 : graceDays;
        // Les modalités antérieures à V30 acceptaient tout versement partiel.
        partialPaymentPolicy = partialPaymentPolicy == null ? PartialPaymentPolicy.ALLOWED : partialPaymentPolicy;
    }
    /** Traitement d'un versement inférieur à la tranche attendue. */
    public enum PartialPaymentPolicy { ALLOWED, DEROGATION_REQUIRED, REFUSED }
    /** Remise proposée par le modèle ; elle n'est jamais appliquée sans choix explicite de l'opérateur. */
    public record DiscountOffer(String label, Value value, LocalDate validUntil, Boolean derogationRequired) {
        public DiscountOffer { derogationRequired = Boolean.TRUE.equals(derogationRequired); }
    }
    public enum Mode { FULL, INSTALLMENTS, DEFERRED, PERIODIC }
    public enum ChargeMode { ANNUAL, RECURRING }
    public enum Periodicity { WEEKLY, MONTHLY, QUARTERLY, SEMIANNUAL, CUSTOM }
    public enum Anchor { FIXED, ENROLLMENT, SCHOOL_START, CONFIRMATION, FIRST_INSTALLMENT, PREVIOUS_INSTALLMENT, DEPOSIT_PAYMENT }
    public enum Basis { TOTAL, BALANCE_AFTER_DEPOSIT }
    public record Value(BigDecimal amount, BigDecimal percentage, Basis basis) { }
    public record DateRule(Anchor anchor, LocalDate date, Integer offsetDays) { }
    public record Item(String label, Value value, DateRule due, Boolean requiredAtEnrollment, Integer graceDays) {
        public Item {
            requiredAtEnrollment = Boolean.TRUE.equals(requiredAtEnrollment);
            graceDays = graceDays == null ? 0 : graceDays;
        }
    }
}
