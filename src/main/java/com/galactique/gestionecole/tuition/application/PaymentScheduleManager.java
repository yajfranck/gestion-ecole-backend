package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import com.galactique.gestionecole.enrollments.application.EnrollmentFinancialSelection;
import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.tuition.domain.*;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.*;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleCalculator.Context;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleCalculator.Result;

/** Internal transactional orchestration. Public entry points enforce permissions and tenant access. */
@Service
public class PaymentScheduleManager {
    private final PaymentScheduleRepository schedules;
    private final TuitionRepository tuition;
    private final AcademicYearRepository years;
    private final EnrollmentRepository enrollments;
    private final Clock clock;
    private final ObjectMapper json;
    public PaymentScheduleManager(PaymentScheduleRepository schedules, TuitionRepository tuition,
        AcademicYearRepository years, EnrollmentRepository enrollments, Clock clock, ObjectMapper json) {
        this.schedules=schedules; this.tuition=tuition; this.years=years; this.enrollments=enrollments; this.clock=clock; this.json=json;
    }
    public LocalDate today(UUID school) { return LocalDate.now(clock.withZone(ZoneId.of(schedules.reminderSettings(school).zoneId()))); }
    public static PaymentPlanTerms legacyTerms() {
        return new PaymentPlanTerms(PaymentPlanTerms.Mode.FULL,PaymentPlanTerms.ChargeMode.ANNUAL,null,null,false,
            null,null,false,true,List.of(),null,null,null,null,null,0);
    }
    public List<Plan> applicablePlans(UUID school, TuitionFee fee, UUID schoolClass, String enrollmentType) {
        return schedules.plans(school).stream().filter(Plan::enabled)
            .filter(plan -> plan.feeTypeId().equals(fee.feeTypeId()))
            .filter(plan -> plan.feeId()==null || plan.feeId().equals(fee.id()))
            .filter(plan -> plan.academicYearId()==null || plan.academicYearId().equals(fee.academicYearId()))
            .filter(plan -> plan.schoolClassId()==null || plan.schoolClassId().equals(schoolClass))
            .filter(plan -> plan.enrollmentType()==null || plan.enrollmentType().equals(enrollmentType)).toList();
    }
    public Plan choosePlan(UUID school, TuitionFee fee, UUID schoolClass, String type,
        EnrollmentFinancialSelection selection, boolean requireChoice) {
        List<Plan> choices=applicablePlans(school,fee,schoolClass,type);
        if(selection!=null && selection.paymentPlanId()!=null) {
            return choices.stream().filter(plan->plan.id().equals(selection.paymentPlanId())).findFirst().orElseThrow(TuitionNotFoundException::new);
        }
        List<Plan> defaults=choices.stream().filter(Plan::defaultPlan).sorted(Comparator.comparingInt(this::specificity).reversed()).toList();
        if(!defaults.isEmpty()) {
            if(defaults.size()>1 && specificity(defaults.get(0))==specificity(defaults.get(1))) {
                throw new TuitionValidationException("Several default plans match this fee; select a paymentPlanId explicitly");
            }
            return defaults.getFirst();
        }
        if(choices.size()==1 && requireChoice) { return choices.getFirst(); }
        if(choices.size()>1 && requireChoice) { throw new TuitionValidationException("Select a paymentPlanId for each fee with multiple plans"); }
        return null;
    }
    private int specificity(Plan p) { return (p.feeId()!=null?8:0)+(p.academicYearId()!=null?4:0)+(p.schoolClassId()!=null?2:0)+(p.enrollmentType()!=null?1:0); }
    public Result calculate(TuitionFee fee, Plan plan, EnrollmentFinancialSelection selection, LocalDate enrolledOn,
        UUID school, LocalDate depositPaidOn) {
        var year=years.findByIdAndEstablishmentId(fee.academicYearId(),school).orElseThrow(TuitionNotFoundException::new);
        var context=new Context(enrolledOn,year.startsOn(),enrolledOn,fee.dueDate(),depositPaidOn);
        try {
            return PaymentScheduleCalculator.calculate(fee.amount(),selection==null?null:selection.discountAmount(),plan==null?legacyTerms():plan.terms(),context);
        } catch(IllegalArgumentException ex) { throw new TuitionValidationException(ex.getMessage()); }
    }
    @Transactional
    public Schedule initialize(StudentFeeCharge charge, Enrollment enrollment, EnrollmentFinancialSelection selection,
        boolean requireChoice, String actor) {
        tuition.findChargeForUpdate(charge.id(),charge.establishmentId(),charge.studentId()).orElseThrow(TuitionNotFoundException::new);
        var existing=schedules.schedule(charge.establishmentId(),charge.studentId(),charge.id());
        if(existing.isPresent()) { validateExistingSelection(existing.get(),selection); return existing.get(); }
        TuitionFee fee=tuition.findFee(charge.feeId(),charge.establishmentId(),charge.academicYearId()).orElseThrow(TuitionNotFoundException::new);
        String type=schedules.renewal(charge.establishmentId(),charge.studentId(),enrollment.id())?"RENEWAL":"NEW";
        Plan plan=choosePlan(charge.establishmentId(),fee,enrollment.schoolClassId(),type,selection,requireChoice);
        if(selection!=null && selection.requiresOverride()) { requireReason(selection.reason()); }
        var enrolledOn=enrollment.createdAt().atZone(ZoneId.of(schedules.reminderSettings(charge.establishmentId()).zoneId())).toLocalDate();
        var result=calculate(fee,plan,selection,enrolledOn,charge.establishmentId(),null);
        if(plan!=null && plan.terms().deferralApprovalRequired() && result.requiredAtEnrollment().compareTo(result.net())<0
            && (selection==null || !selection.approveDeferral())) {
            throw new TuitionValidationException("This deferral requires approval by an authorized user and a reason");
        }
        BigDecimal minimum=selection!=null && selection.overrideMinimum()?BigDecimal.ZERO.setScale(2):result.requiredAtEnrollment();
        var schedule=new Schedule(charge.id(),charge.establishmentId(),charge.studentId(),charge.academicYearId(),enrollment.id(),
            plan==null?null:plan.id(),plan==null && (selection==null || !selection.requiresOverride()),result.gross(),result.discount(),minimum,
            plan==null?legacyTerms():plan.terms(),"ACTIVE",clock.instant(),actor);
        schedules.saveSchedule(schedule);
        tuition.updateChargeAmount(charge.id(),result.net());
        for(var item:result.installments()) { insert(schedule,item); }
        audit(schedule,"INITIALIZED",selection!=null && selection.reason()!=null?selection.reason():"Payment schedule generated",
            List.of(),new InitializationState(schedule,selection,schedules.installments(charge.establishmentId(),charge.studentId(),charge.id())),actor);
        return schedule;
    }
    /** Register the fee's default rules before initializing any current enrollment charges. */
    @Transactional
    public Plan createFeePlan(TuitionFee fee, PaymentPlanTerms terms, String actor) {
        var plan = new Plan(UUID.randomUUID(), fee.establishmentId(), fee.feeTypeId(), fee.id(),
            fee.academicYearId(), null, null, fee.name(), 1, null, true, true, terms, clock.instant(), actor);
        calculate(fee, plan, null, today(fee.establishmentId()), fee.establishmentId(), null);
        schedules.savePlan(plan);
        return plan;
    }

    public void validateExistingSelection(Schedule schedule,EnrollmentFinancialSelection selection) {
        if(selection==null) { return; }
        if(selection.paymentPlanId()!=null && !java.util.Objects.equals(selection.paymentPlanId(),schedule.planId())
            || selection.discountAmount()!=null && selection.discountAmount().compareTo(schedule.discountAmount())!=0
            || selection.overrideMinimum() && schedule.minimumAtEnrollment().signum()!=0) {
            throw new TuitionConflictException();
        }
    }
    @Transactional
    public Schedule ensureLegacy(StudentFeeCharge charge, String actor) {
        var existing=schedules.schedule(charge.establishmentId(),charge.studentId(),charge.id());
        if(existing.isPresent()) { return existing.get(); }
        var enrollment=enrollments.findByEstablishmentIdAndAcademicYearIdAndStudentId(charge.establishmentId(),charge.academicYearId(),charge.studentId());
        var schedule=new Schedule(charge.id(),charge.establishmentId(),charge.studentId(),charge.academicYearId(),enrollment.map(Enrollment::id).orElse(null),
            null,true,charge.amount(),BigDecimal.ZERO.setScale(2),charge.amount(),legacyTerms(),"ACTIVE",clock.instant(),actor);
        schedules.saveSchedule(schedule);
        insert(schedule,new PaymentScheduleCalculator.Installment(0,charge.name(),charge.amount(),charge.dueDate(),charge.dueDate(),true,
            new PaymentPlanTerms.DateRule(PaymentPlanTerms.Anchor.FIXED,charge.dueDate(),null),false));
        // A charge can predate V23 only through an import; preserve its already-recorded payments too.
        for(var payment:tuition.findPayments(charge.id())) { allocate(payment,List.of()); }
        return schedule;
    }
    public void insert(Schedule schedule, PaymentScheduleCalculator.Installment item) {
        schedules.saveInstallment(new Installment(UUID.randomUUID(),schedule.chargeId(),schedule.establishmentId(),schedule.studentId(),
            item.order(),item.label(),item.amount(),item.amount(),BigDecimal.ZERO.setScale(2),item.dueOn(),item.graceEndsOn(),
            item.requiredAtEnrollment(),item.deposit(),item.dateRule(),"ACTIVE",false,null,clock.instant()));
    }
    public record AllocationInput(UUID installmentId, BigDecimal amount) { }
    @Transactional
    public void allocate(TuitionPayment payment, List<AllocationInput> requested) {
        var all=schedules.installments(payment.establishmentId(),payment.studentId(),payment.chargeId());
        BigDecimal remaining=payment.amount();
        if(requested==null || requested.isEmpty()) {
            all=all.stream().filter(item->item.lifecycle().equals("ACTIVE"))
                .sorted(Comparator.comparing(Installment::dueOn,Comparator.nullsLast(Comparator.naturalOrder())).thenComparingInt(Installment::order)).toList();
            for(var item:all) {
                BigDecimal amount=remaining.min(item.balance());
                if(amount.signum()>0) { saveAllocation(payment,item,amount); remaining=remaining.subtract(amount); }
                if(remaining.signum()==0) { break; }
            }
        } else {
            var ids=new java.util.HashSet<UUID>();
            for(var input:requested) {
                if(input==null || input.installmentId()==null || !ids.add(input.installmentId())) {
                    throw new TuitionValidationException("Allocation installment IDs must be unique and non-null");
                }
                var item=all.stream().filter(i->i.id().equals(input.installmentId()) && i.lifecycle().equals("ACTIVE")).findFirst().orElseThrow(TuitionNotFoundException::new);
                BigDecimal amount=PaymentScheduleCalculator.money(input.amount());
                if(amount.signum()<=0 || amount.compareTo(item.balance())>0 || amount.compareTo(remaining)>0) { throw new TuitionConflictException(); }
                saveAllocation(payment,item,amount); remaining=remaining.subtract(amount);
            }
        }
        if(remaining.signum()!=0) { throw new TuitionConflictException(); }
        refreshDatesAndSettlement(payment.establishmentId(),payment.studentId(),payment.chargeId());
    }
    public List<AllocationInput> enrollmentAllocations(UUID school,UUID student,UUID charge,BigDecimal requestedAmount) {
        BigDecimal remaining=PaymentScheduleCalculator.money(requestedAmount);
        var installments=schedules.installments(school,student,charge).stream().filter(item->item.lifecycle().equals("ACTIVE"))
            .sorted(Comparator.comparing(Installment::requiredAtEnrollment).reversed()
                .thenComparing(Installment::dueOn,Comparator.nullsLast(Comparator.naturalOrder())).thenComparingInt(Installment::order)).toList();
        List<AllocationInput> result=new java.util.ArrayList<>();
        for(var item:installments) {
            BigDecimal part=remaining.min(item.balance());
            if(part.signum()>0) { result.add(new AllocationInput(item.id(),part));remaining=remaining.subtract(part); }
            if(remaining.signum()==0) { break; }
        }
        if(remaining.signum()!=0) { throw new TuitionConflictException(); }
        return List.copyOf(result);
    }
    private void saveAllocation(TuitionPayment payment, Installment installment, BigDecimal amount) {
        schedules.allocate(new Allocation(UUID.randomUUID(),payment.id(),installment.id(),payment.chargeId(),payment.establishmentId(),payment.studentId(),amount,BigDecimal.ZERO,clock.instant()));
    }
    public void refreshDatesAndSettlement(UUID school, UUID student, UUID charge) {
        var schedule=schedules.schedule(school,student,charge).orElseThrow(TuitionNotFoundException::new);
        var items=schedules.installments(school,student,charge);
        boolean depositPaid=items.stream().anyMatch(i->i.deposit() && i.balance().signum()==0);
        LocalDate first=null, previous=null;
        var year=years.findByIdAndEstablishmentId(schedule.academicYearId(),school).orElseThrow(TuitionNotFoundException::new);
        LocalDate enrolled=schedule.createdAt().atZone(ZoneId.of(schedules.reminderSettings(school).zoneId())).toLocalDate();
        var context=new Context(enrolled,year.startsOn(),enrolled,enrolled,depositPaid?today(school):null);
        for(var item:items) {
            LocalDate due=item.dueOn(),grace=item.graceEndsOn();
            if(due==null && item.dateRule()!=null) {
                due=PaymentScheduleCalculator.date(item.dateRule(),context,first,previous);
                int graceDays=schedule.terms()==null?0:schedule.terms().graceDays();
                if(schedule.terms()!=null && !item.deposit() && schedule.terms().mode()==PaymentPlanTerms.Mode.INSTALLMENTS) {
                    int index=item.order()-(items.stream().anyMatch(Installment::deposit)?1:0);
                    if(index>=0 && index<schedule.terms().installments().size()) { graceDays=schedule.terms().installments().get(index).graceDays(); }
                }
                grace=due==null?null:due.plusDays(graceDays);
            }
            if(!item.deposit() && first==null) { first=due; }
            previous=due;
            schedules.updateInstallment(item.id(),item.amount(),due,grace,item.lifecycle(),item.deferred(),
                item.balance().signum()==0?(item.settledAt()==null?clock.instant():item.settledAt()):null);
        }
    }
    private record InitializationState(Schedule schedule,EnrollmentFinancialSelection decision,List<Installment> installments) { }
    private record FinancialState(Schedule schedule,Object installments) { }
    public void audit(Schedule schedule,String kind,String reason,Object before,Object after,String actor) {
        if(before instanceof List<?>) { before=new FinancialState(schedule,before); }
        if(after instanceof List<?>) {
            after=new FinancialState(schedules.schedule(schedule.establishmentId(),schedule.studentId(),schedule.chargeId()).orElseThrow(),after);
        }
        schedules.event(schedule.establishmentId(),schedule.studentId(),new Event(UUID.randomUUID(),schedule.chargeId(),kind,
            requireReason(reason),json.writeValueAsString(before),json.writeValueAsString(after),actor,clock.instant()));
    }
    public static String requireReason(String reason) {
        if(reason==null || reason.isBlank() || reason.strip().length()>1000) { throw new TuitionValidationException("A reason of at most 1000 characters is required"); }
        return reason.strip();
    }
}
