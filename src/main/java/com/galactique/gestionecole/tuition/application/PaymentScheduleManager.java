package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import com.galactique.gestionecole.enrollments.application.EnrollmentFinancialSelection;
import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYear;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.students.domain.Student;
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
    public List<Plan> applicablePlans(UUID school, TuitionFee fee, UUID schoolClass, UUID student, String enrollmentType) {
        return applicablePlans(schedules.plans(school),fee,schoolClass,student,enrollmentType);
    }
    private static List<Plan> applicablePlans(List<Plan> plans, TuitionFee fee, UUID schoolClass, UUID student, String enrollmentType) {
        return plans.stream().filter(Plan::enabled)
            .filter(plan -> plan.feeTypeId().equals(fee.feeTypeId()))
            .filter(plan -> plan.feeId()==null || plan.feeId().equals(fee.id()))
            .filter(plan -> plan.academicYearId()==null || plan.academicYearId().equals(fee.academicYearId()))
            .filter(plan -> plan.targets(schoolClass,student))
            .filter(plan -> plan.enrollmentType()==null || plan.enrollmentType().equals(enrollmentType)).toList();
    }
    /**
     * Vrai si le montant ou les conditions du frais ne sont connus qu'à l'inscription : modèle récurrent, calculé selon la date
     * d'inscription, ou modèle propre à une classe que le frais seul ne détermine pas.
     */
    public boolean dependsOnEnrollment(TuitionFee fee,UUID student,String enrollmentType) {
        UUID known=soleClass(fee);
        return schedules.plans(fee.establishmentId()).stream().filter(Plan::enabled)
            .filter(plan->plan.feeTypeId().equals(fee.feeTypeId()))
            .filter(plan->plan.feeId()==null || plan.feeId().equals(fee.id()))
            .filter(plan->plan.academicYearId()==null || plan.academicYearId().equals(fee.academicYearId()))
            .filter(plan->plan.enrollmentType()==null || plan.enrollmentType().equals(enrollmentType))
            .filter(plan->plan.targets(known,student) || !plan.schoolClassIds().isEmpty()
                && (fee.schoolClassIds().isEmpty() || plan.schoolClassIds().stream().anyMatch(fee.schoolClassIds()::contains)))
            .anyMatch(plan->plan.terms().chargeMode()==PaymentPlanTerms.ChargeMode.RECURRING || !plan.targets(known,student));
    }
    /** Classe du frais lorsqu'il n'en vise qu'une. */
    static UUID soleClass(TuitionFee fee) { return fee.schoolClassIds().size()==1?fee.schoolClassIds().iterator().next():null; }
    /** Retire les frais d'une autre classe ouverts avant l'inscription, tant que rien ne les engage. */
    @Transactional
    public void releaseOtherClasses(UUID school,UUID year,UUID student,UUID schoolClass) {
        Map<UUID,TuitionFee> fees=new HashMap<>();
        tuition.findFees(school,year).forEach(fee->fees.put(fee.id(),fee));
        for(var charge:tuition.findChargesForStudentAndYear(school,student,year)) {
            var fee=fees.get(charge.feeId());
            if(fee!=null && !fee.schoolClassIds().isEmpty() && !fee.schoolClassIds().contains(schoolClass)) { tuition.deleteUnusedCharge(charge.id(),school); }
        }
    }
    public Plan choosePlan(UUID school, TuitionFee fee, UUID schoolClass, UUID student, String type,
        EnrollmentFinancialSelection selection, boolean requireChoice) {
        return choosePlan(schedules.plans(school),fee,schoolClass,student,type,selection,requireChoice);
    }
    private Plan choosePlan(List<Plan> plans, TuitionFee fee, UUID schoolClass, UUID student, String type,
        EnrollmentFinancialSelection selection, boolean requireChoice) {
        List<Plan> choices=applicablePlans(plans,fee,schoolClass,student,type);
        if(selection!=null && selection.paymentPlanId()!=null) {
            return choices.stream().filter(plan->plan.id().equals(selection.paymentPlanId())).findFirst().orElseThrow(TuitionNotFoundException::new);
        }
        var preferred=defaultPlan(choices,student);
        if(preferred.isPresent()) { return preferred.get(); }
        if(choices.size()==1 && requireChoice) { return choices.getFirst(); }
        if(choices.size()>1 && requireChoice) { throw new TuitionValidationException("Select a paymentPlanId for each fee with multiple plans"); }
        return null;
    }
    /** Défaut le plus précis ; vide si aucun ne l'emporte, par exemple deux défauts dont les classes se recoupent. */
    private Optional<Plan> defaultPlan(List<Plan> choices,UUID student) {
        List<Plan> defaults=choices.stream().filter(Plan::defaultPlan).sorted(Comparator.comparingInt((Plan plan)->specificity(plan,student)).reversed()).toList();
        boolean tied=defaults.size()>1 && specificity(defaults.get(0),student)==specificity(defaults.get(1),student);
        return tied?Optional.empty():defaults.stream().findFirst();
    }
    /** Vrai si plusieurs modèles conviennent sans qu'un défaut les départage : une personne doit choisir. */
    public boolean selectionRequired(List<Plan> applicable,UUID student) { return applicable.size()>1 && defaultPlan(applicable,student).isEmpty(); }
    /** Un modèle nommant l'élève prime toujours sur un modèle de classe ou général. */
    private int specificity(Plan p,UUID student) { return (student!=null && p.studentIds().contains(student)?16:0)+(p.feeId()!=null?8:0)+(p.academicYearId()!=null?4:0)+(!p.schoolClassIds().isEmpty()?2:0)+(p.enrollmentType()!=null?1:0); }
    public Result calculate(TuitionFee fee, Plan plan, EnrollmentFinancialSelection selection, LocalDate enrolledOn,
        UUID school, LocalDate depositPaidOn) {
        return calculate(fee,plan,selection,enrolledOn,school,depositPaidOn,year(fee));
    }
    private AcademicYear year(TuitionFee fee) {
        return years.findByIdAndEstablishmentId(fee.academicYearId(),fee.establishmentId()).orElseThrow(TuitionNotFoundException::new);
    }
    private Result calculate(TuitionFee fee, Plan plan, EnrollmentFinancialSelection selection, LocalDate enrolledOn,
        UUID school, LocalDate depositPaidOn, AcademicYear year) {
        var context=new Context(enrolledOn,year.startsOn(),enrolledOn,fee.dueDate(),depositPaidOn);
        try {
            return PaymentScheduleCalculator.calculate(fee.amount(),discount(fee,plan,selection,school),plan==null?legacyTerms():plan.terms(),context);
        } catch(IllegalArgumentException ex) { throw new TuitionValidationException(ex.getMessage()); }
    }
    private BigDecimal discount(TuitionFee fee,Plan plan,EnrollmentFinancialSelection selection,UUID school) {
        if(selection==null || !selection.applyProposedDiscount()) { return selection==null?null:selection.discountAmount(); }
        if(selection.discountAmount()!=null) { throw new TuitionValidationException("Use either discountAmount or applyProposedDiscount"); }
        var terms=plan==null?legacyTerms():plan.terms();
        BigDecimal gross=PaymentScheduleCalculator.calculateGross(fee.amount(),terms,today(school));
        return proposedDiscount(terms,gross,school,false,fee.currency());
    }
    /** Montant de la remise du modèle, après contrôle de sa validité et de l'éventuelle dérogation exigée. */
    private BigDecimal proposedDiscount(PaymentPlanTerms terms,BigDecimal gross,UUID school,boolean derogation,String currency) {
        var offer=terms==null?null:terms.discountOffer();
        if(offer==null) { throw new TuitionValidationException("The payment model does not offer a discount"); }
        if(offer.validUntil()!=null && today(school).isAfter(offer.validUntil())) { throw new TuitionValidationException("The proposed discount has expired"); }
        BigDecimal amount=PaymentScheduleCalculator.offeredDiscount(offer,gross);
        if(offer.derogationRequired() && !derogation) { throw PaymentRuleException.discountDerogationRequired(amount,currency); }
        return amount;
    }
    /** Remise du modèle choisie à l'encaissement, avant l'enregistrement du versement. Une créance n'en reçoit qu'une. */
    @Transactional
    public void applyProposedDiscount(StudentFeeCharge charge,Schedule schedule,String derogationReason,String actor) {
        if(schedule.discountAmount().signum()>0 || !schedule.lifecycle().equals("ACTIVE")) { throw new TuitionConflictException(); }
        BigDecimal amount=proposedDiscount(schedule.terms(),schedule.grossAmount(),charge.establishmentId(),derogationReason!=null,charge.currency());
        var before=schedules.installments(charge.establishmentId(),charge.studentId(),charge.id());
        BigDecimal net=schedule.grossAmount().subtract(amount);
        if(net.compareTo(tuition.sumPayments(charge.id()))<0 || net.compareTo(charge.amount())>0) { throw new TuitionConflictException(); }
        reduceBalance(charge,before,charge.amount().subtract(net),"WAIVED");
        tuition.updateChargeAmount(charge.id(),net);
        schedules.updateSchedule(charge.id(),amount,schedule.minimumAtEnrollment().min(net),"ACTIVE");
        String label="Remise du modèle : "+schedule.terms().discountOffer().label();
        audit(schedule,"DISCOUNT",derogationReason==null?label:truncate(label+" — "+derogationReason),before,
            schedules.installments(charge.establishmentId(),charge.studentId(),charge.id()),actor);
    }
    private static String truncate(String value) { return value.length()>1000?value.substring(0,1000):value; }
    /** Réduit la dette en commençant par les échéances les plus lointaines. */
    void reduceBalance(StudentFeeCharge charge,List<Installment> before,BigDecimal reduction,String settledLifecycle) {
        var descending=before.stream().filter(i->i.lifecycle().equals("ACTIVE"))
            .sorted(Comparator.comparing(Installment::dueOn,Comparator.nullsLast(Comparator.naturalOrder())).thenComparingInt(Installment::order).reversed()).toList();
        for(var item:descending) {
            BigDecimal part=reduction.min(item.balance());
            if(part.signum()<=0) { continue; }
            BigDecimal amount=item.amount().subtract(part);
            boolean settled=amount.compareTo(item.paid())==0;
            schedules.updateInstallment(item.id(),amount,item.dueOn(),item.graceEndsOn(),settled?settledLifecycle:item.lifecycle(),item.deferred(),settled?clock.instant():item.settledAt());
            reduction=reduction.subtract(part);
        }
        if(reduction.signum()!=0) { throw new TuitionConflictException(); }
    }
    /**
     * Versement attendu : la plus proche tranche non soldée, ou le minimum d'inscription encore dû s'il est plus faible.
     * Un versement inférieur est « partiel » au sens du modèle.
     */
    public BigDecimal expectedPayment(StudentFeeCharge charge) {
        var items=schedules.installments(charge.establishmentId(),charge.studentId(),charge.id());
        BigDecimal next=items.stream().filter(i->i.lifecycle().equals("ACTIVE") && i.balance().signum()>0)
            .min(Comparator.comparing(Installment::dueOn,Comparator.nullsLast(Comparator.naturalOrder())).thenComparingInt(Installment::order))
            .map(Installment::balance).orElse(BigDecimal.ZERO.setScale(2));
        BigDecimal minimum=schedules.schedule(charge.establishmentId(),charge.studentId(),charge.id()).map(Schedule::minimumAtEnrollment)
            .orElse(BigDecimal.ZERO).subtract(tuition.sumPayments(charge.id()));
        return minimum.signum()>0?next.min(minimum):next;
    }
    /** Contrôle la règle de versement partiel ; retourne vrai quand une dérogation est effectivement utilisée. */
    public boolean checkPartialPayment(StudentFeeCharge charge,Schedule schedule,BigDecimal amount,String derogationReason) {
        return checkPartialPayment(charge,schedule,amount,expectedPayment(charge),derogationReason);
    }
    static boolean acceptsPartialPayment(Schedule schedule) {
        return schedule.terms()==null || schedule.terms().partialPaymentPolicy()==PaymentPlanTerms.PartialPaymentPolicy.ALLOWED;
    }
    boolean checkPartialPayment(StudentFeeCharge charge,Schedule schedule,BigDecimal amount,BigDecimal expected,String derogationReason) {
        var policy=schedule.terms()==null?PaymentPlanTerms.PartialPaymentPolicy.ALLOWED:schedule.terms().partialPaymentPolicy();
        if(policy==PaymentPlanTerms.PartialPaymentPolicy.ALLOWED) { return false; }
        if(amount.compareTo(expected)>=0) { return false; }
        if(policy==PaymentPlanTerms.PartialPaymentPolicy.REFUSED) { throw PaymentRuleException.partialPaymentRefused(expected,charge.currency()); }
        if(derogationReason==null || derogationReason.isBlank()) { throw PaymentRuleException.derogationRequired(expected,charge.currency()); }
        requireReason(derogationReason);
        return true;
    }
    @Transactional
    public Schedule initialize(StudentFeeCharge charge, Enrollment enrollment, EnrollmentFinancialSelection selection,
        boolean requireChoice, String actor) {
        String type=schedules.renewal(charge.establishmentId(),charge.studentId(),enrollment.id(),charge.academicYearId())?"RENEWAL":"NEW";
        return initialize(charge,enrollment.id(),enrollment.schoolClassId(),type,enrolledOn(charge.establishmentId(),enrollment),selection,requireChoice,actor);
    }
    /**
     * Accord explicite d'un report pour une créance créée hors inscription. Il ne s'applique que si le modèle
     * retenu l'exige, afin de ne pas marquer comme dérogatoires des créances ordinaires.
     */
    public EnrollmentFinancialSelection deferralApproval(TuitionFee fee,UUID schoolClass,UUID student,String enrollmentType,
        UUID planId,boolean requireChoice,String reason) {
        return deferralApproval(()->schedules.plans(fee.establishmentId()),fee,schoolClass,student,enrollmentType,planId,requireChoice,reason);
    }
    private EnrollmentFinancialSelection deferralApproval(Supplier<List<Plan>> plans,TuitionFee fee,UUID schoolClass,UUID student,
        String enrollmentType,UUID planId,boolean requireChoice,String reason) {
        var selection=planId==null?null:new EnrollmentFinancialSelection(fee.id(),planId,null,false,false,null);
        if(reason==null || reason.isBlank()) { return selection; }
        var plan=choosePlan(plans.get(),fee,schoolClass,student,enrollmentType,selection,requireChoice);
        return plan!=null && plan.terms().deferralApprovalRequired()
            ?new EnrollmentFinancialSelection(fee.id(),planId,null,true,false,reason.strip()):selection;
    }
    public EnrollmentFinancialSelection deferralApproval(TuitionFee fee,Enrollment enrollment,UUID planId,boolean requireChoice,String reason) {
        String type=schedules.renewal(enrollment.establishmentId(),enrollment.studentId(),enrollment.id(),enrollment.academicYearId())?"RENEWAL":"NEW";
        return deferralApproval(fee,enrollment.schoolClassId(),enrollment.studentId(),type,planId,requireChoice,reason);
    }
    /** Créance encaissée avant l'inscription (préinscription) : aucun dossier d'inscription n'est encore rattaché. */
    @Transactional
    public Schedule initializeBeforeEnrollment(StudentFeeCharge charge, UUID schoolClass, EnrollmentFinancialSelection selection, String actor) {
        return initialize(charge,null,schoolClass,enrollmentType(charge.establishmentId(),charge.studentId(),charge.academicYearId()),today(charge.establishmentId()),selection,true,actor);
    }
    public String enrollmentType(UUID school,UUID student,UUID year) { return schedules.renewal(school,student,new UUID(0,0),year)?"RENEWAL":"NEW"; }
    private Schedule initialize(StudentFeeCharge charge, UUID enrollmentId, UUID schoolClass, String type, LocalDate enrolledOn,
        EnrollmentFinancialSelection selection, boolean requireChoice, String actor) {
        tuition.findChargeForUpdate(charge.id(),charge.establishmentId(),charge.studentId()).orElseThrow(TuitionNotFoundException::new);
        var existing=schedules.schedule(charge.establishmentId(),charge.studentId(),charge.id());
        boolean reopening=existing.isPresent() && enrollmentId!=null
            && schedules.closedByEnrollmentCancellation(charge.establishmentId(),List.of(charge.id())).contains(charge.id());
        if(existing.isPresent() && !reopening) { validateExistingSelection(existing.get(),selection); return existing.get(); }
        TuitionFee fee=tuition.findFee(charge.feeId(),charge.establishmentId(),charge.academicYearId()).orElseThrow(TuitionNotFoundException::new);
        var generated=generate(charge.id(),fee,charge.studentId(),enrollmentId,schoolClass,type,enrolledOn,selection,requireChoice,
            schedules.plans(charge.establishmentId()),year(fee),actor);
        var schedule=generated.schedule();var result=generated.result();
        if(reopening) { return replace(existing.get(),schedule,result,"REOPENED",reason(selection,"Reopened by a new enrollment"),actor); }
        schedules.saveSchedule(schedule);
        tuition.updateChargeAmount(charge.id(),result.net());
        for(var item:result.installments()) { insert(schedule,item); }
        audit(schedule,"INITIALIZED",reason(selection,INITIALIZED),
            List.of(),new InitializationState(schedule,selection,schedules.installments(charge.establishmentId(),charge.studentId(),charge.id())),actor);
        return schedule;
    }
    private static final String INITIALIZED="Payment schedule generated";
    private record Generated(Schedule schedule,Result result) { }
    /** Échéancier d'une créance selon le modèle applicable, sans rien enregistrer. */
    private Generated generate(UUID charge,TuitionFee fee,UUID student,UUID enrollmentId,UUID schoolClass,String type,LocalDate enrolledOn,
        EnrollmentFinancialSelection selection,boolean requireChoice,List<Plan> plans,AcademicYear year,String actor) {
        Plan plan=choosePlan(plans,fee,schoolClass,student,type,selection,requireChoice);
        if(selection!=null && selection.requiresOverride()) { requireReason(selection.reason()); }
        var result=calculate(fee,plan,selection,enrolledOn,fee.establishmentId(),null,year);
        requireDeferralApproval(plan,result,selection);
        BigDecimal minimum=selection!=null && selection.overrideMinimum()?BigDecimal.ZERO.setScale(2):result.requiredAtEnrollment();
        return new Generated(new Schedule(charge,fee.establishmentId(),student,fee.academicYearId(),enrollmentId,
            plan==null?null:plan.id(),plan==null && (selection==null || !selection.requiresOverride()),result.gross(),result.discount(),minimum,
            plan==null?legacyTerms():plan.terms(),"ACTIVE",clock.instant(),actor),result);
    }
    /**
     * Crée ensemble la créance et l'échéancier d'élèves inscrits qui n'ont pas encore ce frais. Mêmes règles et même historique
     * que {@link #initialize}, avec un nombre de requêtes qui ne dépend que des lots.
     */
    @Transactional
    public void initializeAll(TuitionFee fee,List<Enrollment> enrolled,Map<UUID,Student> students,String deferralApprovalReason,String actor) {
        if(enrolled.isEmpty()) { return; }
        UUID school=fee.establishmentId();
        var plans=schedules.plans(school);var year=year(fee);
        var zone=ZoneId.of(schedules.reminderSettings(school).zoneId());
        var renewed=schedules.renewedStudents(school,fee.academicYearId(),enrolled.stream().map(Enrollment::studentId).toList());
        List<StudentFeeCharge> charges=new ArrayList<>();
        List<Schedule> created=new ArrayList<>();
        List<Installment> installments=new ArrayList<>();
        Map<UUID,EnrollmentFinancialSelection> selections=new HashMap<>();
        for(var enrollment:enrolled) {
            var student=students.get(enrollment.studentId());
            String type=renewed.contains(student.id())?"RENEWAL":"NEW";
            var selection=deferralApproval(()->plans,fee,enrollment.schoolClassId(),student.id(),type,null,false,deferralApprovalReason);
            var generated=generate(UUID.randomUUID(),fee,student.id(),enrollment.id(),enrollment.schoolClassId(),type,
                enrollment.createdAt().atZone(zone).toLocalDate(),selection,false,plans,year,actor);
            var schedule=generated.schedule();
            charges.add(new StudentFeeCharge(schedule.chargeId(),fee.id(),school,fee.academicYearId(),student.id(),student.studentNumber(),
                student.firstName(),student.lastName(),fee.name(),generated.result().net(),fee.currency(),fee.dueDate(),Instant.now()));
            created.add(schedule);
            for(var item:generated.result().installments()) { installments.add(installment(schedule,item)); }
            if(selection!=null) { selections.put(schedule.chargeId(),selection); }
        }
        tuition.saveCharges(charges);
        schedules.saveSchedules(created);
        schedules.saveInstallments(installments);
        // Relues en base : l'historique garde exactement les valeurs enregistrées.
        var stored=schedules.installmentsByCharge(school,created.stream().map(Schedule::chargeId).toList());
        schedules.events(school,created.stream().map(schedule->{
            var selection=selections.get(schedule.chargeId());
            return new StudentEvent(schedule.studentId(),event(schedule,"INITIALIZED",reason(selection,INITIALIZED),new FinancialState(schedule,List.of()),
                new InitializationState(schedule,selection,stored.getOrDefault(schedule.chargeId(),List.of())),actor));
        }).toList());
    }
    private static String reason(EnrollmentFinancialSelection selection,String fallback) {
        return selection!=null && selection.reason()!=null?selection.reason():fallback;
    }
    /**
     * Modèles qu'une créance ouverte peut encore adopter ; vide dès qu'un versement ou une décision (remise, report,
     * rééchelonnement) l'a engagée. Un modèle récurrent est exclu : il changerait le montant dû.
     */
    public List<Plan> replacementPlans(TuitionFee fee,StudentFeeCharge charge,UUID schoolClass,String enrollmentType) {
        return replaceable(fee,charge)
            ?applicablePlans(charge.establishmentId(),fee,schoolClass,charge.studentId(),enrollmentType).stream()
                .filter(plan->plan.terms().chargeMode()!=PaymentPlanTerms.ChargeMode.RECURRING).toList()
            :List.of();
    }
    private boolean replaceable(TuitionFee fee,StudentFeeCharge charge) {
        if(charge.amount().compareTo(fee.amount())!=0 || !tuition.findPayments(charge.id()).isEmpty()) { return false; }
        var schedule=schedules.schedule(charge.establishmentId(),charge.studentId(),charge.id());
        if(schedule.isEmpty()) { return true; }
        var current=schedule.get();
        return current.lifecycle().equals("ACTIVE") && (current.legacy() || current.planId()!=null)
            && current.discountAmount().signum()==0 && current.grossAmount().compareTo(charge.amount())==0
            && schedules.installments(charge.establishmentId(),charge.studentId(),charge.id()).stream()
                .allMatch(i->i.lifecycle().equals("ACTIVE") && !i.deferred() && i.amount().compareTo(i.originalAmount())==0);
    }
    /** Date d'inscription de l'élève, repère des échéances relatives ; aujourd'hui avant l'inscription. */
    public LocalDate enrolledOn(UUID school,Enrollment enrollment) {
        return enrollment==null?today(school):enrollment.createdAt().atZone(ZoneId.of(schedules.reminderSettings(school).zoneId())).toLocalDate();
    }
    /** Applique un modèle à une créance ouverte sans versement, à la demande de l'agent qui encaisse. */
    @Transactional
    public void changePlan(StudentFeeCharge charge,TuitionFee fee,Enrollment enrollment,UUID schoolClass,String enrollmentType,
        EnrollmentFinancialSelection selection,String actor) {
        var locked=tuition.findChargeForUpdate(charge.id(),charge.establishmentId(),charge.studentId()).orElseThrow(TuitionNotFoundException::new);
        var current=ensureLegacy(locked,actor);
        // Même refus que pour un modèle différent sur une créance engagée.
        var plan=replacementPlans(fee,locked,schoolClass,enrollmentType).stream()
            .filter(item->item.id().equals(selection.paymentPlanId())).findFirst().orElseThrow(TuitionConflictException::new);
        var result=calculate(fee,plan,selection,enrolledOn(charge.establishmentId(),enrollment),charge.establishmentId(),null);
        requireDeferralApproval(plan,result,selection);
        var schedule=new Schedule(locked.id(),locked.establishmentId(),locked.studentId(),locked.academicYearId(),
            enrollment==null?current.enrollmentId():enrollment.id(),plan.id(),false,result.gross(),result.discount(),
            result.requiredAtEnrollment(),plan.terms(),"ACTIVE",clock.instant(),actor);
        replace(current,schedule,result,"PLAN_CHANGED",reason(selection,"Payment plan selected at collection"),actor);
    }
    private static void requireDeferralApproval(Plan plan,Result result,EnrollmentFinancialSelection selection) {
        if(plan!=null && plan.terms().deferralApprovalRequired() && result.requiredAtEnrollment().compareTo(result.net())<0
            && (selection==null || !selection.approveDeferral())) {
            throw new TuitionValidationException("This deferral requires approval by an authorized user and a reason");
        }
    }
    /** Rang des échéances d'un échéancier rouvert : celles de l'ancienne inscription gardent leur place dans l'historique. */
    static final int REOPENED_ORDER_STEP=1000;
    /**
     * Réinscription après annulation ou choix d'un autre modèle : la créance reprend les nouvelles conditions, déduction faite
     * des versements conservés.
     * Un trop-versé ne crée pas de dette négative : le montant dû est au moins égal à ce qui a déjà été payé.
     */
    private Schedule replace(Schedule closed,Schedule terms,Result result,String kind,String reason,String actor) {
        UUID school=closed.establishmentId(),student=closed.studentId(),charge=closed.chargeId();
        var before=schedules.installments(school,student,charge);
        BigDecimal paid=tuition.sumPayments(charge),net=result.net().max(paid),gross=result.gross().max(net);
        var reopened=new Schedule(charge,school,student,closed.academicYearId(),terms.enrollmentId(),terms.planId(),terms.legacy(),
            gross,gross.subtract(net),terms.minimumAtEnrollment(),terms.terms(),"ACTIVE",terms.createdAt(),actor);
        schedules.reopenSchedule(reopened);
        for(var item:before) {
            if(item.lifecycle().equals("ACTIVE") && item.balance().signum()>0) {
                schedules.updateInstallment(item.id(),item.paid(),item.dueOn(),item.graceEndsOn(),"CANCELLED",item.deferred(),item.settledAt());
            }
        }
        tuition.updateChargeAmount(charge,net);
        java.util.Map<Integer,BigDecimal> due=new java.util.HashMap<>();
        BigDecimal alreadyPaid=paid;
        for(var item:result.installments().stream().sorted(Comparator.comparing(PaymentScheduleCalculator.Installment::requiredAtEnrollment).reversed()
            .thenComparing(PaymentScheduleCalculator.Installment::dueOn,Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparingInt(PaymentScheduleCalculator.Installment::order)).toList()) {
            BigDecimal part=alreadyPaid.min(item.amount());
            due.put(item.order(),item.amount().subtract(part));
            alreadyPaid=alreadyPaid.subtract(part);
        }
        int offset=(before.stream().mapToInt(Installment::order).max().orElse(0)/REOPENED_ORDER_STEP+1)*REOPENED_ORDER_STEP;
        for(var item:result.installments()) {
            BigDecimal amount=due.get(item.order());
            if(amount.signum()>0) {
                insert(reopened,new PaymentScheduleCalculator.Installment(offset+item.order(),item.label(),amount,item.dueOn(),item.graceEndsOn(),
                    item.requiredAtEnrollment(),item.dateRule(),item.deposit()));
            }
        }
        refreshDatesAndSettlement(school,student,charge);
        audit(closed,kind,reason,before,
            schedules.installments(school,student,charge),actor);
        return reopened;
    }
    /** Register the fee's default rules before initializing any current enrollment charges. */
    @Transactional
    public Plan createFeePlan(TuitionFee fee, PaymentPlanTerms terms, String actor) {
        var plan = new Plan(UUID.randomUUID(), fee.establishmentId(), fee.feeTypeId(), fee.id(),
            fee.academicYearId(), List.of(), List.of(), null, fee.name(), 1, null, true, true, terms, clock.instant(), actor);
        calculate(fee, plan, null, today(fee.establishmentId()), fee.establishmentId(), null);
        schedules.savePlan(plan);
        return plan;
    }

    /**
     * Aligne le règlement propre à un frais modifié : nouvelles conditions, retour au modèle du type, ou conservation.
     * Les versions remplacées restent en base ; un montant que les tranches conservées ne couvrent pas est refusé.
     */
    public void updateFeePlans(TuitionFee fee, PaymentPlanTerms terms, boolean remove, String actor) {
        var current = schedules.plans(fee.establishmentId()).stream().filter(plan->plan.enabled() && fee.id().equals(plan.feeId())).toList();
        if(terms != null || remove) {
            current.forEach(plan->schedules.disablePlan(fee.establishmentId(),plan.id()));
            if(terms != null) { createFeePlan(fee,terms,actor); }
            return;
        }
        for(var plan:current) {
            var kept = plan;
            if(!plan.feeTypeId().equals(fee.feeTypeId())) {
                // Un modèle ne s'applique qu'aux frais de son type.
                kept = new Plan(UUID.randomUUID(),plan.establishmentId(),fee.feeTypeId(),fee.id(),plan.academicYearId(),plan.schoolClassIds(),plan.studentIds(),
                    plan.enrollmentType(),plan.name(),plan.version()+1,plan.id(),plan.defaultPlan(),true,plan.terms(),clock.instant(),actor);
                schedules.disablePlan(fee.establishmentId(),plan.id());
                schedules.savePlan(kept);
            }
            calculate(fee,kept,null,today(fee.establishmentId()),fee.establishmentId(),null);
        }
    }

    public void validateExistingSelection(Schedule schedule,EnrollmentFinancialSelection selection) {
        if(selection==null) { return; }
        if(selection.paymentPlanId()!=null && !java.util.Objects.equals(selection.paymentPlanId(),schedule.planId())
            || selection.discountAmount()!=null && selection.discountAmount().compareTo(schedule.discountAmount())!=0
            || selection.applyProposedDiscount() && schedule.discountAmount().signum()==0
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
        schedules.saveInstallment(installment(schedule,item));
    }
    private Installment installment(Schedule schedule, PaymentScheduleCalculator.Installment item) {
        return new Installment(UUID.randomUUID(),schedule.chargeId(),schedule.establishmentId(),schedule.studentId(),
            item.order(),item.label(),item.amount(),item.amount(),BigDecimal.ZERO.setScale(2),item.dueOn(),item.graceEndsOn(),
            item.requiredAtEnrollment(),item.deposit(),item.dateRule(),"ACTIVE",false,null,clock.instant());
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
    private void saveAllocation(TuitionPayment payment, Installment installment, BigDecimal amount) {
        schedules.allocate(new Allocation(UUID.randomUUID(),payment.id(),installment.id(),payment.chargeId(),payment.establishmentId(),payment.studentId(),amount,BigDecimal.ZERO,clock.instant()));
    }
    public void refreshDatesAndSettlement(UUID school, UUID student, UUID charge) {
        var schedule=schedules.schedule(school,student,charge).orElseThrow(TuitionNotFoundException::new);
        var items=schedules.installments(school,student,charge);
        boolean depositPaid=items.stream().anyMatch(Installment::deposit)
            && items.stream().filter(Installment::deposit).allMatch(i->i.balance().signum()==0);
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
                    int index=item.order()%REOPENED_ORDER_STEP-(items.stream().anyMatch(Installment::deposit)?1:0);
                    if(index>=0 && index<schedule.terms().installments().size()) { graceDays=schedule.terms().installments().get(index).graceDays(); }
                }
                grace=due==null?null:due.plusDays(graceDays);
            }
            // Les échéances d'une inscription annulée ne servent pas de repère aux nouvelles.
            if(!item.createdAt().isBefore(schedule.createdAt())) {
                if(!item.deposit() && first==null) { first=due; }
                previous=due;
            }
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
        schedules.event(schedule.establishmentId(),schedule.studentId(),event(schedule,kind,reason,before,after,actor));
    }
    private Event event(Schedule schedule,String kind,String reason,Object before,Object after,String actor) {
        return new Event(UUID.randomUUID(),schedule.chargeId(),kind,
            requireReason(reason),json.writeValueAsString(before),json.writeValueAsString(after),actor,clock.instant());
    }
    public static String requireReason(String reason) {
        if(reason==null || reason.isBlank() || reason.strip().length()>1000) { throw new TuitionValidationException("A reason of at most 1000 characters is required"); }
        return reason.strip();
    }
}
