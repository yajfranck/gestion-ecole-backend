package com.galactique.gestionecole.tuition.application;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.galactique.gestionecole.tuition.domain.*;

/** Internal policy shared by all payment channels. No mutable/cached balances. */
@Service
public class PaymentOrderService {
    private final PaymentOrderRepository orders;
    private final TuitionRepository tuition;
    private final PaymentScheduleRepository schedules;
    private final PaymentScheduleManager manager;
    public PaymentOrderService(PaymentOrderRepository orders, TuitionRepository tuition,
        PaymentScheduleRepository schedules, PaymentScheduleManager manager) {
        this.orders=orders; this.tuition=tuition; this.schedules=schedules; this.manager=manager;
    }
    public PaymentOrder.Configuration configuration(UUID school) { return orders.configuration(school); }
    public int priority(PaymentOrder.Configuration config, UUID feeTypeId) {
        return config.feeTypes().stream().filter(t -> t.feeTypeId().equals(feeTypeId)).mapToInt(PaymentOrder.Type::priority).findFirst().orElse(Integer.MAX_VALUE);
    }
    public int chargePriority(PaymentOrder.Configuration config, StudentFeeCharge charge) {
        var fee=tuition.findFee(charge.feeId(),charge.establishmentId(),charge.academicYearId()).orElseThrow(TuitionNotFoundException::new);
        return priority(config,fee.feeTypeId());
    }
    public List<StudentFeeCharge> ordered(List<StudentFeeCharge> charges) {
        if(charges.isEmpty()) { return charges; }
        var config=configuration(charges.getFirst().establishmentId());
        if(!config.enabled()) { return charges; }
        Map<UUID,Integer> priorities=new HashMap<>();
        for(var charge:charges) { priorities.put(charge.id(),chargePriority(config,charge)); }
        return charges.stream().sorted(Comparator.comparingInt((StudentFeeCharge c)->priorities.get(c.id())).thenComparing(StudentFeeCharge::id)).toList();
    }
    public PaymentOrder.Eligibility eligibility(StudentFeeCharge target) {
        return eligibilities(List.of(target)).get(target.id());
    }
    private record Scope(UUID school,UUID student,UUID year) { }
    /** A single request snapshot per student/year, reused for every displayed fee. */
    public Map<UUID,PaymentOrder.Eligibility> eligibilities(List<StudentFeeCharge> targets) {
        Map<UUID,PaymentOrder.Eligibility> result=new HashMap<>();
        Map<Scope,List<StudentFeeCharge>> groups=new LinkedHashMap<>();
        for(var target:targets) { groups.computeIfAbsent(new Scope(target.establishmentId(),target.studentId(),target.academicYearId()),key->new ArrayList<>()).add(target); }
        Map<UUID,PaymentOrder.Configuration> configs=new HashMap<>();
        for(var entry:groups.entrySet()) {
            var scope=entry.getKey();var config=configs.computeIfAbsent(scope.school(),this::configuration);
            Map<UUID,TuitionFee> fees=new HashMap<>();tuition.findFees(scope.school(),scope.year()).forEach(fee->fees.put(fee.id(),fee));
            Map<UUID,PaymentOrder.Type> types=new HashMap<>();config.feeTypes().forEach(type->types.put(type.feeTypeId(),type));
            List<PaymentOrder.Debt> debts=List.of();
            if(config.enabled()) {
                int maximum=entry.getValue().stream().mapToInt(charge->priority(config,fee(fees,charge).feeTypeId())).max().orElse(0);
                debts=debts(config,scope.school(),scope.student(),scope.year(),fees,types,maximum);
            }
            var today=manager.today(scope.school());
            for(var target:entry.getValue()) { result.put(target.id(),PaymentOrder.evaluate(config,priority(config,fee(fees,target).feeTypeId()),debts,today)); }
        }
        return Map.copyOf(result);
    }
    /**
     * Éligibilité au rattachement à une salle : sans type de frais cible, tous les types bloquants
     * comptent, d'où la priorité sentinelle {@link Integer#MAX_VALUE}. Seules les créances existantes
     * de l'élève pour l'année sont évaluées.
     */
    public Map<UUID,PaymentOrder.Eligibility> classroomAssignmentEligibilities(UUID school,UUID year,Collection<UUID> students) {
        var config=configuration(school);
        Map<UUID,PaymentOrder.Eligibility> result=new HashMap<>();
        if(students.isEmpty()) { return Map.of(); }
        Map<UUID,TuitionFee> fees=new HashMap<>();
        Map<UUID,PaymentOrder.Type> types=new HashMap<>();
        if(config.enabled()) {
            tuition.findFees(school,year).forEach(fee->fees.put(fee.id(),fee));
            config.feeTypes().forEach(type->types.put(type.feeTypeId(),type));
        }
        var today=manager.today(school);
        for(var student:students) {
            List<PaymentOrder.Debt> debts=config.enabled()?debts(config,school,student,year,fees,types,Integer.MAX_VALUE):List.of();
            result.put(student,PaymentOrder.evaluate(config,Integer.MAX_VALUE,debts,today));
        }
        return Map.copyOf(result);
    }
    private List<PaymentOrder.Debt> debts(PaymentOrder.Configuration config,UUID school,UUID student,UUID year,
        Map<UUID,TuitionFee> fees,Map<UUID,PaymentOrder.Type> types,int maximum) {
        List<PaymentOrder.Debt> debts=new ArrayList<>();
        for(var charge:tuition.findChargesForStudentAndYear(school,student,year)) {
            var type=types.get(fee(fees,charge).feeTypeId());
            if(type==null || !type.blocking() || type.priority()>=maximum) { continue; }
            var schedule=schedules.schedule(school,student,charge.id());
            if(schedule.isPresent() && !schedule.get().lifecycle().equals("ACTIVE")) { continue; }
            var paid=tuition.sumPayments(charge.id());var remaining=charge.amount().subtract(paid);
            if(remaining.signum()<=0) { continue; }
            var installments=config.mode()==PaymentOrder.Mode.DUE_INSTALLMENTS?schedules.installments(school,student,charge.id()):List.<PaymentScheduleRepository.Installment>of();
            if(config.mode()==PaymentOrder.Mode.DUE_INSTALLMENTS && schedule.isEmpty()) {
                // Historic charges keep their own due date until an individual schedule is initialized.
                installments=List.of(new PaymentScheduleRepository.Installment(charge.id(),charge.id(),charge.establishmentId(),charge.studentId(),0,
                    charge.name(),charge.amount(),charge.amount(),paid,charge.dueDate(),charge.dueDate(),false,false,null,"ACTIVE",false,null,charge.createdAt()));
            }
            debts.add(new PaymentOrder.Debt(charge,type,true,remaining,installments));
        }
        return debts;
    }
    private static TuitionFee fee(Map<UUID,TuitionFee> fees,StudentFeeCharge charge) {
        var fee=fees.get(charge.feeId());if(fee==null) { throw new TuitionNotFoundException(); }return fee;
    }
    @Transactional public void validate(StudentFeeCharge charge) {
        var result=eligibility(charge);
        if(result.blocked()) { throw new PaymentOrderBlockedException(result); }
    }
}
