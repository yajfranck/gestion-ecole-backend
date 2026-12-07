package com.galactique.gestionecole.tuition.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Immutable, versioned financial rules. Money values are never represented as floating point. */
public record PaymentPlanTerms(Mode mode, ChargeMode chargeMode, Value deposit, DateRule depositDate,
    Boolean depositRequired, Value minimumAtEnrollment, BigDecimal maximumDeferred,
    Boolean deferralApprovalRequired, Boolean fullPaymentBeforeConfirmation,
    List<Item> installments, Periodicity periodicity, LocalDate startsOn, LocalDate endsOn,
    Integer installmentCount, Integer paymentDay, Integer graceDays) {
    public PaymentPlanTerms {
        installments = installments == null ? List.of() : List.copyOf(installments);
        depositRequired = Boolean.TRUE.equals(depositRequired);
        deferralApprovalRequired = Boolean.TRUE.equals(deferralApprovalRequired);
        fullPaymentBeforeConfirmation = fullPaymentBeforeConfirmation == null ? mode == Mode.FULL : fullPaymentBeforeConfirmation;
        graceDays = graceDays == null ? 0 : graceDays;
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
