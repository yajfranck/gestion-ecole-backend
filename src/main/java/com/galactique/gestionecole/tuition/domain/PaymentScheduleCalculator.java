package com.galactique.gestionecole.tuition.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.galactique.gestionecole.tuition.domain.PaymentPlanTerms.*;

/** Pure calculator: previews and persisted schedules share exactly the same rules. */
public final class PaymentScheduleCalculator {
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private PaymentScheduleCalculator() { }
    public record Context(LocalDate enrolledOn, LocalDate schoolStartsOn, LocalDate confirmedOn,
        LocalDate feeDueOn, LocalDate depositPaidOn) { }
    public record Installment(int order, String label, BigDecimal amount, LocalDate dueOn,
        LocalDate graceEndsOn, boolean requiredAtEnrollment, DateRule dateRule, boolean deposit) { }
    public record Result(BigDecimal gross, BigDecimal discount, BigDecimal net,
        BigDecimal requiredAtEnrollment, List<Installment> installments) { }

    public static Result calculate(BigDecimal price, BigDecimal discount, PaymentPlanTerms terms, Context context) {
        validateTerms(terms);
        require(context != null && context.enrolledOn() != null && context.schoolStartsOn() != null
            && context.confirmedOn() != null && context.feeDueOn() != null, "Date context is incomplete");
        BigDecimal unit = money(price);
        require(unit.signum() > 0, "Price must be positive");
        require(terms.graceDays() >= 0 && terms.graceDays() <= 365, "Grace days must be between 0 and 365");
        List<LocalDate> periodicDates = terms.mode() == Mode.PERIODIC ? periodicDates(terms) : List.of();
        require(terms.chargeMode() != ChargeMode.RECURRING || terms.mode() == Mode.PERIODIC,
            "Recurring charges require a periodic plan");
        if (terms.chargeMode() == ChargeMode.RECURRING) {
            periodicDates = periodicDates.stream().filter(date -> !date.isBefore(context.enrolledOn())).toList();
            require(!periodicDates.isEmpty(), "No recurring period remains after enrollment");
        }
        BigDecimal gross = terms.chargeMode() == ChargeMode.RECURRING
            ? unit.multiply(BigDecimal.valueOf(periodicDates.size())) : unit;
        gross = money(gross);
        BigDecimal reduction = money(discount == null ? BigDecimal.ZERO : discount);
        require(reduction.compareTo(gross) <= 0, "Discount exceeds the gross amount");
        BigDecimal net = gross.subtract(reduction);
        BigDecimal deposit = net.signum() == 0 ? BigDecimal.ZERO.setScale(2) : value(terms.deposit(), net, net);
        BigDecimal undiscountedDeposit = value(terms.deposit(), gross, gross);
        require(undiscountedDeposit.compareTo(gross) <= 0, "Deposit exceeds the gross amount");
        if (reduction.signum() > 0) { deposit = deposit.min(net); }
        require(deposit.compareTo(net) <= 0, "Deposit exceeds the net amount");
        require(!terms.depositRequired() || deposit.signum() > 0 || net.signum() == 0, "A required deposit must have a positive value");
        List<Installment> result = new ArrayList<>();
        LocalDate previous = null;
        if (deposit.signum() > 0) {
            DateRule date = terms.depositDate() == null ? new DateRule(Anchor.ENROLLMENT, null, 0) : terms.depositDate();
            require(date.anchor() != Anchor.FIRST_INSTALLMENT && date.anchor() != Anchor.PREVIOUS_INSTALLMENT
                && date.anchor() != Anchor.DEPOSIT_PAYMENT, "Deposit cannot depend on an installment or its own payment");
            LocalDate due = date(date, context, null, null);
            result.add(item(0, "Acompte", deposit, due, terms.depositRequired(), terms.graceDays(), date, true));
            previous = due;
        }
        BigDecimal balance = net.subtract(deposit);
        if (balance.signum() > 0) {
            if (terms.mode() == Mode.INSTALLMENTS) {
                require(!terms.installments().isEmpty() && terms.installments().size() <= 500, "Provide between 1 and 500 installments");
                BigDecimal rawTotal = terms.installments().stream().map(item -> rawValue(item.value(), net, balance)).reduce(BigDecimal.ZERO, BigDecimal::add);
                boolean discountedFixed = reduction.signum() > 0 && terms.installments().stream().allMatch(item -> item.value().amount() != null)
                    && rawTotal.compareTo(gross.subtract(undiscountedDeposit)) == 0;
                require(discountedFixed || rawTotal.compareTo(balance) == 0, "Installment values must cover exactly the balance before rounding");
                BigDecimal assigned = BigDecimal.ZERO.setScale(2);
                LocalDate first = null;
                for (int index = 0; index < terms.installments().size(); index++) {
                    Item spec = terms.installments().get(index);
                    require(spec != null && spec.label() != null && !spec.label().isBlank() && spec.label().length() <= 120,
                        "Each installment needs a label of at most 120 characters");
                    BigDecimal amount = value(spec.value(), net, balance);
                    require(spec.value() != null && amount.signum() > 0, "Installment value must be positive");
                    if (discountedFixed) { amount = amount.min(balance.subtract(assigned)); }
                    if (amount.signum() == 0) { continue; }
                    // A rounding remainder of at most one cent per percentage item goes to the last item.
                    if (index == terms.installments().size() - 1 && spec.value().percentage() != null
                        && balance.subtract(assigned.add(amount)).abs().compareTo(new BigDecimal("0.01").multiply(BigDecimal.valueOf(terms.installments().size()))) <= 0) {
                        amount = balance.subtract(assigned);
                    }
                    require(amount.signum() > 0 && assigned.add(amount).compareTo(balance) <= 0, "Installments exceed the remaining balance");
                    LocalDate due = date(spec.due(), context, first, previous);
                    result.add(item(result.size(), spec.label().strip(), amount, due, spec.requiredAtEnrollment(), spec.graceDays(), spec.due(), false));
                    if (index == 0) { first = due; }
                    previous = due;
                    assigned = assigned.add(amount);
                }
                require(assigned.compareTo(balance) == 0, "Installments must sum exactly to the balance after deposit");
            } else if (terms.mode() == Mode.PERIODIC) {
                boolean customValues = terms.periodicity() == Periodicity.CUSTOM && terms.installments().stream().anyMatch(item -> item.value() != null);
                if (customValues) {
                    BigDecimal raw = periodicDates.stream().map(date -> terms.installments().stream().filter(item -> item.due().date().equals(date)).findFirst().orElseThrow())
                        .map(item -> rawValue(item.value(), net, balance)).reduce(BigDecimal.ZERO, BigDecimal::add);
                    require(raw.compareTo(balance) == 0, "Custom periodic values must cover exactly the balance before rounding");
                }
                BigDecimal each = balance.divide(BigDecimal.valueOf(periodicDates.size()), 2, RoundingMode.DOWN);
                require(each.signum() > 0, "Amount is too small for the number of installments");
                BigDecimal assigned = BigDecimal.ZERO.setScale(2);
                for (int index = 0; index < periodicDates.size(); index++) {
                    LocalDate periodicDate = periodicDates.get(index);
                    Item customItem = customValues ? terms.installments().stream().filter(item -> item.due().date().equals(periodicDate)).findFirst().orElseThrow() : null;
                    BigDecimal amount = customValues ? value(customItem.value(), net, balance)
                        : index == periodicDates.size() - 1 ? balance.subtract(assigned) : each;
                    if (customValues && index == periodicDates.size() - 1 && customItem.value().percentage() != null) {
                        amount = balance.subtract(assigned);
                    }
                    require(amount.signum() > 0 && assigned.add(amount).compareTo(balance) <= 0, "Custom periodic amounts exceed the balance");
                    LocalDate due = periodicDates.get(index);
                    result.add(item(result.size(), "Échéance " + (index + 1), amount, due, false, terms.graceDays(),
                        new DateRule(Anchor.FIXED, due, null), false));
                    assigned = assigned.add(amount);
                }
                require(assigned.compareTo(balance) == 0, "Custom periodic amounts must equal the balance");
            } else {
                require(terms.installments().size() <= 1, "Full or deferred plans accept at most one balance date");
                DateRule rule = terms.installments().isEmpty() ? new DateRule(Anchor.FIXED, context.feeDueOn(), null)
                    : terms.installments().getFirst().due();
                LocalDate due = date(rule, context, null, previous);
                result.add(item(result.size(), "Solde", balance, due,
                    terms.mode() == Mode.FULL && terms.fullPaymentBeforeConfirmation(), terms.graceDays(), rule, false));
            }
        }
        BigDecimal minimum = net.signum() == 0 ? BigDecimal.ZERO.setScale(2) : value(terms.minimumAtEnrollment(), net, balance);
        BigDecimal undiscountedMinimum=value(terms.minimumAtEnrollment(),gross,gross.subtract(undiscountedDeposit));
        require(undiscountedMinimum.compareTo(gross)<=0,"Enrollment minimum exceeds the gross amount");
        if(reduction.signum()>0) { minimum=minimum.min(net); }
        BigDecimal mandatory = result.stream().filter(Installment::requiredAtEnrollment).map(Installment::amount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        minimum = minimum.max(mandatory);
        if (terms.mode() == Mode.FULL && terms.fullPaymentBeforeConfirmation()) { minimum = net; }
        if (terms.maximumDeferred() != null) {
            BigDecimal maximum = money(terms.maximumDeferred());
            minimum = minimum.max(net.subtract(maximum));
        }
        require(minimum.compareTo(net) <= 0, "Enrollment minimum exceeds the net amount");
        require(result.stream().map(Installment::amount).reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(net) == 0,
            "Installment total does not equal the net amount");
        return new Result(gross, reduction, net, money(minimum), List.copyOf(result));
    }

    /** Montant brut d'une créance créée à la date donnée, récurrences restantes comprises. */
    public static BigDecimal calculateGross(BigDecimal price, PaymentPlanTerms terms, LocalDate enrolledOn) {
        if (terms.chargeMode() != ChargeMode.RECURRING) { return money(price); }
        long periods = periodicDates(terms).stream().filter(date -> !date.isBefore(enrolledOn)).count();
        return money(price.multiply(BigDecimal.valueOf(Math.max(1, periods))));
    }

    public static void validateTerms(PaymentPlanTerms terms) {
        require(terms != null && terms.mode() != null && terms.chargeMode() != null, "Plan mode and chargeMode are required");
        require(terms.graceDays() >= 0 && terms.graceDays() <= 365, "Grace days must be between 0 and 365");
        validateValue(terms.deposit(), false);
        validateValue(terms.minimumAtEnrollment(), false);
        if (terms.maximumDeferred() != null) { money(terms.maximumDeferred()); }
        require(terms.chargeMode() != ChargeMode.RECURRING || terms.mode() == Mode.PERIODIC, "Recurring charges require a periodic plan");
        if (terms.mode() == Mode.PERIODIC) { periodicDates(terms); }
        if (terms.mode() == Mode.INSTALLMENTS) { require(!terms.installments().isEmpty() && terms.installments().size() <= 500, "Provide between 1 and 500 installments"); }
        if (terms.mode() == Mode.FULL || terms.mode() == Mode.DEFERRED) { require(terms.installments().size() <= 1, "Provide at most one balance date"); }
        boolean hasDeposit = terms.deposit() != null && (terms.deposit().amount() != null ? terms.deposit().amount().signum() > 0 : terms.deposit().percentage().signum() > 0);
        require(!terms.depositRequired() || hasDeposit, "A required deposit must have a positive value");
        if (terms.depositDate() != null) {
            validateDate(terms.depositDate());
            require(terms.depositDate().anchor() != Anchor.FIRST_INSTALLMENT && terms.depositDate().anchor() != Anchor.PREVIOUS_INSTALLMENT
                && terms.depositDate().anchor() != Anchor.DEPOSIT_PAYMENT, "Deposit date cannot depend on installments or its own payment");
        }
        for (int index = 0; index < terms.installments().size(); index++) {
            Item item = terms.installments().get(index);
            require(item != null && item.label() != null && !item.label().isBlank() && item.label().length() <= 120
                && item.graceDays() >= 0 && item.graceDays() <= 365, "Invalid installment label or grace period");
            validateDate(item.due());
            validateValue(item.value(), terms.mode() == Mode.INSTALLMENTS);
            require(index > 0 || item.due().anchor() != Anchor.FIRST_INSTALLMENT, "The first installment cannot reference itself");
            require(index > 0 || hasDeposit || item.due().anchor() != Anchor.PREVIOUS_INSTALLMENT, "The first installment has no previous installment");
            require(hasDeposit || item.due().anchor() != Anchor.DEPOSIT_PAYMENT, "A deposit-relative date requires a deposit");
        }
        if (terms.discountOffer() != null) {
            var offer = terms.discountOffer();
            require(offer.label() != null && !offer.label().isBlank() && offer.label().length() <= 120, "A discount offer needs a label of at most 120 characters");
            validateValue(offer.value(), true);
            require(offer.value().amount() == null ? offer.value().percentage().signum() > 0 : offer.value().amount().signum() > 0, "A discount offer must have a positive value");
            require(offer.value().basis() == null || offer.value().basis() == Basis.TOTAL, "A discount offer applies to the total amount");
        }
        if (terms.periodicity() == Periodicity.CUSTOM && terms.installments().stream().anyMatch(item -> item.value() != null)) {
            require(terms.installments().stream().allMatch(item -> item.value() != null), "All custom periodic installments need values, or none");
        }
    }
    private static void validateDate(DateRule rule) {
        require(rule != null && rule.anchor() != null, "An installment date rule is required");
        if (rule.anchor() == Anchor.FIXED) { require(rule.date() != null && rule.offsetDays() == null, "A fixed date requires only date"); }
        else { require(rule.date() == null && rule.offsetDays() != null && Math.abs((long) rule.offsetDays()) <= 3660, "A relative date requires only offsetDays within -3660..3660"); }
    }
    private static void validateValue(Value value, boolean required) {
        require(!required || value != null, "An installment value is required");
        if (value == null) { return; }
        require((value.amount() == null) != (value.percentage() == null), "Specify exactly one amount or percentage");
        if (value.amount() != null) { money(value.amount()); }
        else { require(value.percentage().signum() >= 0 && value.percentage().compareTo(HUNDRED) <= 0 && value.percentage().scale() <= 4, "Percentage must be between 0 and 100 with at most four decimals"); }
    }
    /** Montant de la remise proposée, calculé sur le montant brut et plafonné à celui-ci. */
    public static BigDecimal offeredDiscount(PaymentPlanTerms.DiscountOffer offer, BigDecimal gross) {
        return offer == null ? BigDecimal.ZERO.setScale(2) : value(offer.value(), gross, gross).min(gross);
    }
    private static BigDecimal rawValue(Value value, BigDecimal total, BigDecimal balance) {
        validateValue(value, true);
        return value.amount() != null ? value.amount() : (value.basis() == Basis.BALANCE_AFTER_DEPOSIT ? balance : total).multiply(value.percentage()).divide(HUNDRED);
    }
    public static BigDecimal money(BigDecimal value) {
        require(value != null && value.signum() >= 0 && value.scale() <= 2 && value.compareTo(new BigDecimal("9999999999.99")) <= 0,
            "Money must be non-negative with at most two decimals and ten integer digits");
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }
    private static BigDecimal value(Value value, BigDecimal total, BigDecimal remaining) {
        if (value == null) { return BigDecimal.ZERO.setScale(2); }
        require((value.amount() == null) != (value.percentage() == null), "Specify exactly one amount or percentage");
        if (value.amount() != null) { return money(value.amount()); }
        require(value.percentage().signum() >= 0 && value.percentage().compareTo(HUNDRED) <= 0
            && value.percentage().scale() <= 4, "Percentage must be between 0 and 100 with at most four decimals");
        return (value.basis() == Basis.BALANCE_AFTER_DEPOSIT ? remaining : total)
            .multiply(value.percentage()).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }
    public static LocalDate date(DateRule rule, Context context, LocalDate first, LocalDate previous) {
        require(rule != null && rule.anchor() != null, "An installment date rule is required");
        if (rule.anchor() == Anchor.FIXED) { require(rule.date() != null, "A fixed date is required"); return rule.date(); }
        require(rule.date() == null && rule.offsetDays() != null && Math.abs((long) rule.offsetDays()) <= 3660,
            "A relative date needs an offset between -3660 and 3660 days and no fixed date");
        LocalDate anchor = switch (rule.anchor()) {
            case ENROLLMENT -> context.enrolledOn();
            case SCHOOL_START -> context.schoolStartsOn();
            case CONFIRMATION -> context.confirmedOn();
            case DEPOSIT_PAYMENT -> context.depositPaidOn();
            case FIRST_INSTALLMENT -> first;
            case PREVIOUS_INSTALLMENT -> previous;
            default -> throw new IllegalArgumentException("Unsupported date anchor");
        };
        if (anchor == null && rule.anchor() != Anchor.DEPOSIT_PAYMENT
            && rule.anchor() != Anchor.PREVIOUS_INSTALLMENT && rule.anchor() != Anchor.FIRST_INSTALLMENT) {
            throw new IllegalArgumentException("Date anchor is missing");
        }
        return anchor == null ? null : anchor.plusDays(rule.offsetDays());
    }
    private static Installment item(int order, String label, BigDecimal amount, LocalDate due, boolean required,
        int grace, DateRule rule, boolean deposit) {
        require(grace >= 0 && grace <= 365, "Grace days must be between 0 and 365");
        return new Installment(order, label, amount, due, due == null ? null : due.plusDays(grace), required, rule, deposit);
    }
    public static List<LocalDate> periodicDates(PaymentPlanTerms terms) {
        require(terms.periodicity() != null && terms.startsOn() != null && terms.endsOn() != null
            && !terms.endsOn().isBefore(terms.startsOn()), "Periodic plans require a frequency and a valid start/end range");
        require(terms.installmentCount() == null || terms.installmentCount() > 0 && terms.installmentCount() <= 500,
            "installmentCount must be between 1 and 500");
        require(terms.paymentDay() == null || terms.paymentDay() >= 1 && terms.paymentDay() <= 31,
            "paymentDay must be between 1 and 31");
        List<LocalDate> dates = new ArrayList<>();
        if (terms.periodicity() == Periodicity.CUSTOM) {
            require(!terms.installments().isEmpty() && terms.installments().size() <= 500, "Custom frequency requires fixed installment dates");
            for (Item item : terms.installments()) {
                require(item != null && item.due() != null && item.due().anchor() == Anchor.FIXED && item.due().date() != null,
                    "Custom periodic dates must be fixed");
                dates.add(item.due().date());
            }
        } else {
            for (int index = 0; index < 501; index++) {
                LocalDate cursor = terms.periodicity() == Periodicity.WEEKLY ? terms.startsOn().plusWeeks(index)
                    : terms.startsOn().plusMonths((long) index * switch (terms.periodicity()) {
                        case MONTHLY -> 1; case QUARTERLY -> 3; case SEMIANNUAL -> 6; default -> 0;
                    });
                if (terms.paymentDay() != null && terms.periodicity() != Periodicity.WEEKLY) {
                    cursor = cursor.withDayOfMonth(Math.min(terms.paymentDay(), cursor.lengthOfMonth()));
                }
                if (cursor.isAfter(terms.endsOn()) || terms.installmentCount() != null && dates.size() == terms.installmentCount()) { break; }
                if (!cursor.isBefore(terms.startsOn())) { dates.add(cursor); }
            }
        }
        require(!dates.isEmpty() && dates.size() <= 500, "Periodic schedule must contain between 1 and 500 dates");
        require(terms.installmentCount() == null || dates.size() == terms.installmentCount(), "Date range does not contain the requested installment count");
        LocalDate previous = null;
        for (LocalDate date : dates) {
            require(!date.isBefore(terms.startsOn()) && !date.isAfter(terms.endsOn()) && (previous == null || date.isAfter(previous)),
                "Periodic dates must be ordered, unique and within the period");
            previous = date;
        }
        return List.copyOf(dates);
    }
    private static void require(boolean valid, String message) { if (!valid) { throw new IllegalArgumentException(message); } }
}
