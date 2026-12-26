package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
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
        var types=feeTypes(charges);
        return charges.stream().sorted(Comparator.comparingInt((StudentFeeCharge c)->priority(config,types.get(c.feeId()))).thenComparing(StudentFeeCharge::id)).toList();
    }
    public PaymentOrder.Eligibility eligibility(StudentFeeCharge target) {
        return eligibilities(List.of(target)).get(target.id());
    }
    private record Scope(UUID school,UUID year) { }
    /** Lecture en lot : le nombre de requêtes ne dépend ni du nombre d'élèves ni du nombre de créances. */
    public Map<UUID,PaymentOrder.Eligibility> eligibilities(List<StudentFeeCharge> targets) {
        Map<UUID,PaymentOrder.Eligibility> result=new HashMap<>();
        Map<Scope,List<StudentFeeCharge>> groups=new LinkedHashMap<>();
        for(var target:targets) { groups.computeIfAbsent(new Scope(target.establishmentId(),target.academicYearId()),key->new ArrayList<>()).add(target); }
        groups.forEach((scope,charges)->{
            var config=configuration(scope.school());
            var types=feeTypes(charges);
            Map<UUID,List<PaymentOrder.Debt>> debts=Map.of();
            if(config.enabled()) {
                int maximum=charges.stream().mapToInt(charge->priority(config,types.get(charge.feeId()))).max().orElse(0);
                debts=debts(config,scope.school(),scope.year(),charges.stream().map(StudentFeeCharge::studentId).toList(),maximum);
            }
            var today=manager.today(scope.school());
            for(var target:charges) { result.put(target.id(),PaymentOrder.evaluate(config,priority(config,types.get(target.feeId())),debts.getOrDefault(target.studentId(),List.of()),today)); }
        });
        return Map.copyOf(result);
    }
    /**
     * Éligibilité au rattachement à une salle : sans type de frais cible, tous les types bloquants
     * comptent, d'où la priorité sentinelle {@link Integer#MAX_VALUE}. Seules les créances existantes
     * de l'élève pour l'année sont évaluées.
     */
    public Map<UUID,PaymentOrder.Eligibility> classroomAssignmentEligibilities(UUID school,UUID year,Collection<UUID> students) {
        if(students.isEmpty()) { return Map.of(); }
        var config=configuration(school);
        Map<UUID,PaymentOrder.Eligibility> result=new HashMap<>();
        Map<UUID,List<PaymentOrder.Debt>> debts=config.enabled()?debts(config,school,year,students,Integer.MAX_VALUE):Map.of();
        var today=manager.today(school);
        for(var student:students) {
            result.put(student,PaymentOrder.evaluate(config,Integer.MAX_VALUE,debts.getOrDefault(student,List.of()),today));
        }
        return Map.copyOf(result);
    }
    /** Dettes bloquantes de chaque élève, pour les types de priorité inférieure à {@code maximum}. */
    private Map<UUID,List<PaymentOrder.Debt>> debts(PaymentOrder.Configuration config,UUID school,UUID year,Collection<UUID> students,int maximum) {
        Map<UUID,PaymentOrder.Type> types=new HashMap<>();config.feeTypes().forEach(type->types.put(type.feeTypeId(),type));
        var charges=tuition.findChargesForStudentsAndYear(school,students,year);
        var chargeTypes=feeTypes(charges);
        var candidates=charges.stream().filter(charge->{
            var type=types.get(chargeTypes.get(charge.feeId()));
            return type!=null && type.blocking() && type.priority()<maximum;
        }).toList();
        var ids=candidates.stream().map(StudentFeeCharge::id).toList();
        var lifecycles=schedules.lifecycleByCharge(school,ids);
        var payments=schedules.paidByCharge(school,ids);
        Map<UUID,List<PaymentScheduleRepository.Installment>> installments=config.mode()==PaymentOrder.Mode.DUE_INSTALLMENTS?schedules.installmentsByCharge(school,ids):Map.of();
        Map<UUID,List<PaymentOrder.Debt>> result=new HashMap<>();
        for(var charge:candidates) {
            var lifecycle=lifecycles.get(charge.id());
            if(lifecycle!=null && !lifecycle.equals("ACTIVE")) { continue; }
            var paid=payments.getOrDefault(charge.id(),BigDecimal.ZERO);var remaining=charge.amount().subtract(paid);
            if(remaining.signum()<=0) { continue; }
            var items=installments.getOrDefault(charge.id(),List.of());
            if(config.mode()==PaymentOrder.Mode.DUE_INSTALLMENTS && lifecycle==null) {
                // Historic charges keep their own due date until an individual schedule is initialized.
                items=List.of(new PaymentScheduleRepository.Installment(charge.id(),charge.id(),charge.establishmentId(),charge.studentId(),0,
                    charge.name(),charge.amount(),charge.amount(),paid,charge.dueDate(),charge.dueDate(),false,false,null,"ACTIVE",false,null,charge.createdAt()));
            }
            result.computeIfAbsent(charge.studentId(),key->new ArrayList<>())
                .add(new PaymentOrder.Debt(charge,types.get(chargeTypes.get(charge.feeId())),true,remaining,items));
        }
        return result;
    }
    private Map<UUID,UUID> feeTypes(List<StudentFeeCharge> charges) {
        return tuition.findFeeTypeIds(charges.stream().map(StudentFeeCharge::feeId).toList());
    }
    @Transactional public void validate(StudentFeeCharge charge) {
        var result=eligibility(charge);
        if(result.blocked()) { throw new PaymentOrderBlockedException(result); }
    }
}
