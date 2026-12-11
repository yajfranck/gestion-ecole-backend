package com.galactique.gestionecole.tuition.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Priority is independent from enrollment minimums and whether a fee is mandatory. */
public final class PaymentOrder {
    private PaymentOrder() { }
    public enum Mode { FULL_PAYMENT, DUE_INSTALLMENTS }
    public record Type(UUID feeTypeId, String name, int priority, boolean blocking) { }
    public record Configuration(boolean enabled, Mode mode, long version, List<Type> feeTypes) { }
    public record BlockingFee(UUID chargeId, UUID feeId, UUID feeTypeId, String name, int priority,
        BigDecimal remainingDue, BigDecimal remainingTotal, String currency) { }
    public record Eligibility(boolean enabled, Mode mode, int priority, boolean blocked, List<BlockingFee> blockingFees) { }
    public record Debt(StudentFeeCharge charge, Type type, boolean active, BigDecimal remaining,
        List<PaymentScheduleRepository.Installment> installments) { }

    public static Eligibility evaluate(Configuration config, int priority, List<Debt> debts, LocalDate today) {
        List<BlockingFee> blockers = config.enabled() ? debts.stream()
            .filter(d -> d.active() && d.type().blocking() && d.type().priority() < priority && d.remaining().signum() > 0)
            .map(d -> {
                BigDecimal due = config.mode() == Mode.FULL_PAYMENT ? d.remaining() : d.installments().stream()
                    .filter(i -> i.lifecycle().equals("ACTIVE") && i.dueOn() != null && !i.dueOn().isAfter(today))
                    .map(i -> i.balance().max(BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add);
                return new BlockingFee(d.charge().id(), d.charge().feeId(), d.type().feeTypeId(), d.charge().name(),
                    d.type().priority(), due, d.remaining(), d.charge().currency());
            }).filter(b -> b.remainingDue().signum() > 0)
            .sorted(java.util.Comparator.comparingInt(BlockingFee::priority).thenComparing(BlockingFee::chargeId)).toList() : List.of();
        return new Eligibility(config.enabled(), config.mode(), priority, !blockers.isEmpty(), blockers);
    }
}
