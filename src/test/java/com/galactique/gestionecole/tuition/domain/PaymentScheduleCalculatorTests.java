package com.galactique.gestionecole.tuition.domain;

import static org.junit.jupiter.api.Assertions.*;
import static com.galactique.gestionecole.tuition.domain.PaymentPlanTerms.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaymentScheduleCalculatorTests {
    private static BigDecimal amount(String value) { return new BigDecimal(value); }
    private static final PaymentScheduleCalculator.Context CONTEXT = new PaymentScheduleCalculator.Context(
        LocalDate.of(2028,9,10),LocalDate.of(2028,9,1),LocalDate.of(2028,9,10),LocalDate.of(2029,6,30),null);
    private static DateRule fixed(String date) { return new DateRule(Anchor.FIXED,LocalDate.parse(date),null); }
    private static Value percent(String value) { return new Value(null,amount(value),Basis.TOTAL); }
    private static Value cash(String value) { return new Value(amount(value),null,null); }
    private static Item item(String label,Value value,String date) { return new Item(label,value,fixed(date),false,5); }
    private static PaymentPlanTerms plan(Mode mode,Value deposit,List<Item> items) {
        return new PaymentPlanTerms(mode,ChargeMode.ANNUAL,deposit,null,deposit!=null,null,null,false,
            mode==Mode.FULL,items,null,null,null,null,null,5);
    }
    @Test void splitsThreePercentagesWithoutDuplicatingTheFee() {
        var result=PaymentScheduleCalculator.calculate(amount("300000.00"),null,plan(Mode.INSTALLMENTS,null,List.of(
            item("Première",percent("40"),"2028-09-15"),item("Deuxième",percent("30"),"2029-01-15"),item("Troisième",percent("30"),"2029-04-15"))),CONTEXT);
        assertEquals(List.of(amount("120000.00"),amount("90000.00"),amount("90000.00")),result.installments().stream().map(PaymentScheduleCalculator.Installment::amount).toList());
        assertEquals(amount("300000.00"),result.net());
        assertEquals(amount("0.00"),result.requiredAtEnrollment());
    }
    @Test void deductsDepositFromBalanceAndRequiresOnlyTheDeposit() {
        var result=PaymentScheduleCalculator.calculate(amount("300000"),null,plan(Mode.INSTALLMENTS,cash("75000"),List.of(
            item("T1",cash("75000"),"2028-10-15"),item("T2",cash("75000"),"2029-01-15"),item("T3",cash("75000"),"2029-04-15"))),CONTEXT);
        assertEquals(amount("75000.00"),result.requiredAtEnrollment());
        assertEquals(amount("300000.00"),result.installments().stream().map(PaymentScheduleCalculator.Installment::amount).reduce(BigDecimal.ZERO,BigDecimal::add));
        assertTrue(result.installments().getFirst().deposit());
    }
    @Test void fullPaymentRequiresNetAfterScholarship() {
        var result=PaymentScheduleCalculator.calculate(amount("300000"),amount("50000"),plan(Mode.FULL,null,List.of()),CONTEXT);
        assertEquals(amount("250000.00"),result.net());
        assertEquals(result.net(),result.requiredAtEnrollment());
    }
    @Test void deferredPaymentAllowsNoImmediatePaymentAndRelativeEnrollmentDate() {
        var terms=plan(Mode.DEFERRED,null,List.of(new Item("Report",null,new DateRule(Anchor.ENROLLMENT,null,30),false,5)));
        var result=PaymentScheduleCalculator.calculate(amount("100"),null,terms,CONTEXT);
        assertEquals(amount("0.00"),result.requiredAtEnrollment());
        assertEquals(LocalDate.of(2028,10,10),result.installments().getFirst().dueOn());
        assertEquals(LocalDate.of(2028,10,15),result.installments().getFirst().graceEndsOn());
    }
    @Test void distributesRoundingRemainderExactly() {
        var terms=plan(Mode.INSTALLMENTS,null,List.of(item("1",percent("33.3333"),"2028-10-01"),item("2",percent("33.3333"),"2028-11-01"),item("3",percent("33.3334"),"2028-12-01")));
        var result=PaymentScheduleCalculator.calculate(amount("100"),null,terms,CONTEXT);
        assertEquals(List.of(amount("33.33"),amount("33.33"),amount("33.34")),result.installments().stream().map(PaymentScheduleCalculator.Installment::amount).toList());
    }
    private PaymentPlanTerms periodic(ChargeMode mode) {
        return new PaymentPlanTerms(Mode.PERIODIC,mode,null,null,false,null,null,false,false,List.of(),
            Periodicity.MONTHLY,LocalDate.of(2028,1,31),LocalDate.of(2028,3,31),3,31,0);
    }
    @Test void clampsMonthEndsAndRestoresDay31AcrossLeapFebruary() {
        var result=PaymentScheduleCalculator.calculate(amount("100"),null,periodic(ChargeMode.ANNUAL),CONTEXT);
        assertEquals(List.of(LocalDate.of(2028,1,31),LocalDate.of(2028,2,29),LocalDate.of(2028,3,31)),result.installments().stream().map(PaymentScheduleCalculator.Installment::dueOn).toList());
        assertEquals(amount("100.00"),result.net());
    }
    @Test void distinguishesRecurringPriceFromAnAnnualFeeSplitInThree() {
        var result=PaymentScheduleCalculator.calculate(amount("100"),null,periodic(ChargeMode.RECURRING),new PaymentScheduleCalculator.Context(LocalDate.of(2028,1,1),CONTEXT.schoolStartsOn(),CONTEXT.confirmedOn(),CONTEXT.feeDueOn(),null));
        assertEquals(amount("300.00"),result.net());
        assertEquals(List.of(amount("100.00"),amount("100.00"),amount("100.00")),result.installments().stream().map(PaymentScheduleCalculator.Installment::amount).toList());
    }
    @Test void leavesDepositRelativeDatePendingUntilActualDepositSettlement() {
        var terms=plan(Mode.INSTALLMENTS,cash("25"),List.of(new Item("Solde",cash("75"),new DateRule(Anchor.DEPOSIT_PAYMENT,null,60),false,0)));
        var preview=PaymentScheduleCalculator.calculate(amount("100"),null,terms,CONTEXT);
        assertNull(preview.installments().getLast().dueOn());
        var paidContext=new PaymentScheduleCalculator.Context(CONTEXT.enrolledOn(),CONTEXT.schoolStartsOn(),CONTEXT.confirmedOn(),CONTEXT.feeDueOn(),LocalDate.of(2028,9,15));
        var result=PaymentScheduleCalculator.calculate(amount("100"),null,terms,paidContext);
        assertEquals(LocalDate.of(2028,11,14),result.installments().getLast().dueOn());
    }
    @Test void rejectsNegativeAmountsInconsistentTotalsAndExcessiveDiscounts() {
        assertThrows(IllegalArgumentException.class,()->PaymentScheduleCalculator.calculate(amount("-1"),null,plan(Mode.FULL,null,List.of()),CONTEXT));
        assertThrows(IllegalArgumentException.class,()->PaymentScheduleCalculator.calculate(amount("100"),null,plan(Mode.INSTALLMENTS,null,List.of(item("1",cash("99"),"2028-10-01"))),CONTEXT));
        assertThrows(IllegalArgumentException.class,()->PaymentScheduleCalculator.calculate(amount("100"),amount("101"),plan(Mode.FULL,null,List.of()),CONTEXT));
    }
    @Test void recurringEnrollmentInFebruaryDoesNotBillTheJanuarySubscription() {
        var context = new PaymentScheduleCalculator.Context(LocalDate.of(2028,2,20),CONTEXT.schoolStartsOn(),CONTEXT.confirmedOn(),CONTEXT.feeDueOn(),null);
        var result=PaymentScheduleCalculator.calculate(amount("100"),null,periodic(ChargeMode.RECURRING),context);
        assertEquals(amount("200.00"),result.net());
        assertEquals(2,result.installments().size());
    }
    @Test void rejectsSelfReferencingDatesAndPercentagesThatDoNotCoverTheBalance() {
        var circular=plan(Mode.INSTALLMENTS,null,List.of(new Item("Self",cash("100"),new DateRule(Anchor.FIRST_INSTALLMENT,null,1),false,0)));
        assertThrows(IllegalArgumentException.class,()->PaymentScheduleCalculator.calculate(amount("100"),null,circular,CONTEXT));
        var insufficient=plan(Mode.INSTALLMENTS,null,List.of(item("1",percent("99.99"),"2028-10-01")));
        assertThrows(IllegalArgumentException.class,()->PaymentScheduleCalculator.calculate(amount("100"),null,insufficient,CONTEXT));
    }
    @Test void aFullScholarshipWaivesTheDepositRatherThanCreatingAnExtraDebt() {
        var result=PaymentScheduleCalculator.calculate(amount("100"),amount("100"),plan(Mode.FULL,cash("25"),List.of()),CONTEXT);
        assertEquals(amount("0.00"),result.net());
        assertEquals(amount("0.00"),result.requiredAtEnrollment());
        assertTrue(result.installments().isEmpty());
    }

    @Test void partialScholarshipReducesLastFixedInstallmentsWithoutChangingTheTotal() {
        var terms=plan(Mode.INSTALLMENTS,cash("75"),List.of(item("1",cash("75"),"2028-10-01"),item("2",cash("75"),"2028-11-01"),item("3",cash("75"),"2028-12-01")));
        var result=PaymentScheduleCalculator.calculate(amount("300"),amount("100"),terms,CONTEXT);
        assertEquals(amount("200.00"),result.net());
        assertEquals(List.of(amount("75.00"),amount("75.00"),amount("50.00")),result.installments().stream().map(PaymentScheduleCalculator.Installment::amount).toList());
        var largerScholarship=PaymentScheduleCalculator.calculate(amount("300"),amount("250"),terms,CONTEXT);
        assertEquals(amount("50.00"),largerScholarship.requiredAtEnrollment());
        assertEquals(1,largerScholarship.installments().size());
    }
    @Test void fullBeforeConfirmationIncludesEvenAnOptionalDeposit() {
        var terms=new PaymentPlanTerms(Mode.FULL,ChargeMode.ANNUAL,cash("25"),null,false,null,null,false,true,List.of(),null,null,null,null,null,0);
        var result=PaymentScheduleCalculator.calculate(amount("100"),null,terms,CONTEXT);
        assertEquals(amount("100.00"),result.requiredAtEnrollment());
    }

}
