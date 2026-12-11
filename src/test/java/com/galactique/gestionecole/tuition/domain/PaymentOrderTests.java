package com.galactique.gestionecole.tuition.domain;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.galactique.gestionecole.tuition.domain.PaymentOrder.*;

class PaymentOrderTests {
    private static final LocalDate TODAY=LocalDate.of(2026,12,10);
    private final UUID school=UUID.randomUUID(),student=UUID.randomUUID(),year=UUID.randomUUID();
    private Debt debt(int rank,boolean blocking,boolean active,String remaining,LocalDate due,String paid) {
        var charge=new StudentFeeCharge(UUID.randomUUID(),UUID.randomUUID(),school,year,student,"1","A","B","Frais",new BigDecimal("100"),"USD",due,Instant.EPOCH);
        var item=new PaymentScheduleRepository.Installment(UUID.randomUUID(),charge.id(),school,student,0,"Solde",new BigDecimal("100"),new BigDecimal("100"),new BigDecimal(paid),due,due==null?null:due.plusDays(10),false,false,null,"ACTIVE",false,null,Instant.EPOCH);
        return new Debt(charge,new Type(UUID.randomUUID(),"Type",rank,blocking),active,new BigDecimal(remaining),List.of(item));
    }
    private Eligibility evaluate(Mode mode,int priority,List<Debt> debts) { return PaymentOrder.evaluate(new Configuration(true,mode,0,List.of()),priority,debts,TODAY); }
    @Test void onlyApplicableActiveBlockingLowerRanksArePrerequisites() {
        var blocking=debt(1,true,true,"80",TODAY,"20");
        var result=evaluate(Mode.FULL_PAYMENT,3,List.of(debt(1,false,true,"100",TODAY,"0"),debt(2,true,false,"100",TODAY,"0"),
            debt(2,true,true,"0",TODAY,"100"),debt(3,true,true,"100",TODAY,"0"),debt(4,true,true,"100",TODAY,"0"),blocking));
        assertTrue(result.blocked());assertEquals(List.of(blocking.charge().id()),result.blockingFees().stream().map(BlockingFee::chargeId).toList());
        assertEquals(new BigDecimal("80"),result.blockingFees().getFirst().remainingDue());
    }
    @Test void dueDateIsInclusiveGraceDoesNotChangePayabilityAndUndatedInstallmentsAreFuture() {
        assertTrue(evaluate(Mode.DUE_INSTALLMENTS,2,List.of(debt(1,true,true,"1",TODAY,"99"))).blocked());
        assertFalse(evaluate(Mode.DUE_INSTALLMENTS,2,List.of(debt(1,true,true,"100",TODAY.plusDays(1),"0"),debt(1,true,true,"100",null,"0"))).blocked());
    }
    @Test void disabledPolicyNeverBlocksAndFullModeIncludesFutureAndUndatedDebt() {
        var debts=List.of(debt(1,true,true,"100",null,"0"));
        assertFalse(PaymentOrder.evaluate(new Configuration(false,Mode.FULL_PAYMENT,0,List.of()),2,debts,TODAY).blocked());
        assertTrue(evaluate(Mode.FULL_PAYMENT,2,debts).blocked());
    }
}
