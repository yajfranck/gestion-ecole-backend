package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.enrollments.application.EnrollmentFinancialSelection;
import com.galactique.gestionecole.enrollments.domain.Enrollment;
import com.galactique.gestionecole.enrollments.domain.EnrollmentRepository;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYear;
import com.galactique.gestionecole.schoolclasses.domain.AcademicYearRepository;
import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.tuition.domain.*;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.*;

/** Point d'entrée unique de l'encaissement : le formulaire puis le versement dépendent du type de frais et de son modèle. */
@Service
public class FeeCollectionService {
    private final PaymentScheduleApplicationService access;
    private final PaymentScheduleManager manager;
    private final PaymentScheduleRepository schedules;
    private final TuitionApplicationService fees;
    private final TuitionRepository tuition;
    private final TuitionPaymentRecorder recorder;
    private final PaymentOrderService paymentOrder;
    private final AcademicYearRepository years;
    private final EnrollmentRepository enrollments;
    private final StudentRepository students;
    public FeeCollectionService(PaymentScheduleApplicationService access,PaymentScheduleManager manager,PaymentScheduleRepository schedules,
        TuitionApplicationService fees,TuitionRepository tuition,TuitionPaymentRecorder recorder,PaymentOrderService paymentOrder,
        AcademicYearRepository years,EnrollmentRepository enrollments,StudentRepository students) {
        this.access=access;this.manager=manager;this.schedules=schedules;this.fees=fees;this.tuition=tuition;this.recorder=recorder;
        this.paymentOrder=paymentOrder;this.years=years;this.enrollments=enrollments;this.students=students;
    }
    public enum NextStep { IDENTIFY_STUDENT, ENROLL_STUDENT, COLLECT }
    public record DiscountProposal(String label,BigDecimal amount,LocalDate validUntil,boolean derogationRequired) { }
    /** Un frais encaissable. Sans modèle choisi, les montants calculés restent absents. */
    public record Option(TuitionFee fee,UUID chargeId,List<Plan> allowedPlans,UUID selectedPlanId,boolean selectionRequired,
        BigDecimal gross,BigDecimal discount,BigDecimal net,BigDecimal paid,BigDecimal balance,BigDecimal expectedAmount,
        PaymentPlanTerms.PartialPaymentPolicy partialPaymentPolicy,DiscountProposal discountProposal,
        List<PaymentScheduleCalculator.Installment> installments,PaymentOrder.Eligibility paymentEligibility) { }
    public record Form(TuitionFeeType feeType,NextStep nextStep,boolean studentCreationAllowed,boolean descriptionRequired,
        boolean customFeeAllowed,UUID studentId,UUID enrollmentId,UUID schoolClassId,List<Option> options) { }
    public record OtherFee(String description,BigDecimal amount,String currency,LocalDate dueDate) { }
    public record Command(UUID studentId,UUID feeTypeId,UUID feeId,OtherFee otherFee,UUID schoolClassId,UUID paymentPlanId,
        BigDecimal amount,String paymentMethodCode,String reference,String description,boolean applyProposedDiscount,String derogationReason,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) List<Integer> installmentOrders) { }
    public record Result(UUID feeId,UUID chargeId,BigDecimal discount,BigDecimal net,BigDecimal totalPaid,BigDecimal balance,TuitionPayment payment) { }

    private static boolean is(TuitionFeeType type,DefaultTuitionFeeType expected) { return expected.code().equals(type.code()); }

    @Transactional(readOnly=true)
    public Form form(UUID school,UUID year,UUID feeTypeId,UUID studentId,UUID schoolClassId,UUID planId,EmployeeActor actor) {
        access.requireSchool(school,actor);
        requireYear(school,year);
        var type=tuition.findFeeType(feeTypeId,school).filter(TuitionFeeType::enabled).orElseThrow(TuitionNotFoundException::new);
        boolean admission=is(type,DefaultTuitionFeeType.PRE_REGISTRATION) || is(type,DefaultTuitionFeeType.REGISTRATION);
        boolean other=is(type,DefaultTuitionFeeType.OTHER);
        if(studentId==null) { return new Form(type,NextStep.IDENTIFY_STUDENT,admission,other,other,null,null,null,List.of()); }
        requireStudent(school,studentId);
        var enrollment=enrollment(school,year,studentId);
        UUID classId=enrollment.map(Enrollment::schoolClassId).orElse(schoolClassId);
        // Sans créance ouverte, seule la préinscription se crée à l'encaissement avant l'inscription ; les créances ouvertes sont réglables.
        boolean beforeEnrollment=is(type,DefaultTuitionFeeType.PRE_REGISTRATION);
        Map<UUID,StudentFeeCharge> charges=new HashMap<>();
        tuition.findChargesForStudentAndYear(school,studentId,year).forEach(charge->charges.put(charge.feeId(),charge));
        List<Option> options=new ArrayList<>();
        for(var fee:tuition.findFees(school,year)) {
            if(!fee.enabled() || !type.id().equals(fee.feeTypeId())) { continue; }
            var charge=charges.get(fee.id());
            if(charge!=null) { options.add(option(fee,charge,classId==null?PaymentScheduleManager.soleClass(fee):classId,enrollment.orElse(null),planId)); }
            else if((enrollment.isPresent() || beforeEnrollment) && applies(fee,studentId,classId)) {
                options.add(option(school,fee,studentId,classId,enrollment.orElse(null),planId));
            }
        }
        boolean collect=enrollment.isPresent() || beforeEnrollment || !options.isEmpty();
        return new Form(type,collect?NextStep.COLLECT:NextStep.ENROLL_STUDENT,admission,other,other && enrollment.isPresent(),
            studentId,enrollment.map(Enrollment::id).orElse(null),classId,List.copyOf(options));
    }

    /**
     * Tant qu'aucun versement n'engage la créance, un modèle créé après elle reste applicable ; ensuite elle garde ses conditions.
     */
    private Option option(TuitionFee fee,StudentFeeCharge charge,UUID classId,Enrollment enrollment,UUID planId) {
        UUID school=charge.establishmentId();
        var current=chargeOption(fee,charge);
        String type=enrollmentType(school,charge.studentId(),fee.academicYearId(),enrollment);
        List<Plan> plans=new ArrayList<>(manager.replacementPlans(fee,charge,classId,type));
        if(plans.isEmpty()) { return current; }
        // Le modèle actuel reste proposé en premier.
        for(var plan:current.allowedPlans()) { plans.removeIf(item->item.id().equals(plan.id()));plans.addFirst(plan); }
        UUID requested=plans.stream().map(Plan::id).filter(id->id.equals(planId)).findFirst().orElse(current.selectedPlanId());
        if(requested==null) {
            // Créance ouverte sans modèle : même choix par défaut qu'une créance à créer.
            try { requested=manager.choosePlan(school,fee,classId,charge.studentId(),type,null,true).id(); }
            catch(TuitionValidationException ambiguous) {
                return new Option(fee,charge.id(),plans,null,true,null,null,null,current.paid(),null,null,
                    PaymentPlanTerms.PartialPaymentPolicy.ALLOWED,null,List.of(),current.paymentEligibility());
            }
        }
        UUID selected=requested;
        // Le modèle par défaut peut être récurrent : il ne s'applique pas à une créance déjà ouverte.
        var plan=plans.stream().filter(item->item.id().equals(selected)).findFirst().orElse(null);
        if(plan==null || selected.equals(current.selectedPlanId())) {
            return new Option(fee,charge.id(),plans,current.selectedPlanId(),false,current.gross(),current.discount(),current.net(),current.paid(),
                current.balance(),current.expectedAmount(),current.partialPaymentPolicy(),current.discountProposal(),current.installments(),current.paymentEligibility());
        }
        return simulate(fee,charge.id(),plans,plan,manager.enrolledOn(school,enrollment),school,current.paymentEligibility());
    }

    private Option chargeOption(TuitionFee fee,StudentFeeCharge charge) {
        var schedule=schedules.schedule(charge.establishmentId(),charge.studentId(),charge.id());
        BigDecimal paid=tuition.sumPayments(charge.id()),balance=charge.amount().subtract(paid);
        var terms=schedule.map(Schedule::terms).orElse(null);
        BigDecimal gross=schedule.map(Schedule::grossAmount).orElse(charge.amount());
        BigDecimal discount=schedule.map(Schedule::discountAmount).orElse(BigDecimal.ZERO.setScale(2));
        var plans=schedule.map(Schedule::planId).flatMap(id->schedules.plan(charge.establishmentId(),id)).stream().toList();
        var installments=schedules.installments(charge.establishmentId(),charge.studentId(),charge.id()).stream()
            .filter(i->i.lifecycle().equals("ACTIVE") && i.balance().signum()>0)
            .map(i->new PaymentScheduleCalculator.Installment(i.order(),i.label(),i.balance(),i.dueOn(),i.graceEndsOn(),i.requiredAtEnrollment(),i.dateRule(),i.deposit())).toList();
        var proposal=discount.signum()==0 && balance.signum()>0?proposal(terms,gross,charge.establishmentId()):null;
        if(proposal!=null && gross.subtract(proposal.amount()).compareTo(paid)<0) { proposal=null; }
        return new Option(fee,charge.id(),plans,plans.isEmpty()?null:plans.getFirst().id(),false,gross,discount,charge.amount(),paid,balance,
            schedule.isPresent()?manager.expectedPayment(charge):balance,policy(terms),proposal,installments,paymentOrder.eligibility(charge));
    }

    private Option option(UUID school,TuitionFee fee,UUID studentId,UUID classId,Enrollment enrollment,UUID planId) {
        String type=enrollmentType(school,studentId,fee.academicYearId(),enrollment);
        var plans=manager.applicablePlans(school,fee,classId,studentId,type);
        UUID requested=plans.stream().map(Plan::id).filter(id->id.equals(planId)).findFirst().orElse(null);
        boolean selectionRequired=requested==null && manager.selectionRequired(plans,studentId);
        BigDecimal zero=BigDecimal.ZERO.setScale(2);
        if(selectionRequired) {
            return new Option(fee,null,plans,null,true,null,null,null,zero,null,null,PaymentPlanTerms.PartialPaymentPolicy.ALLOWED,null,List.of(),null);
        }
        var selection=requested==null?null:new EnrollmentFinancialSelection(fee.id(),requested,null,false,false,null);
        var plan=manager.choosePlan(school,fee,classId,studentId,type,selection,true);
        return simulate(fee,null,plans,plan,manager.today(school),school,null);
    }

    /** Montants et tranches qu'aurait la créance avec ce modèle, sans rien enregistrer. */
    private Option simulate(TuitionFee fee,UUID chargeId,List<Plan> plans,Plan plan,LocalDate enrolledOn,UUID school,PaymentOrder.Eligibility eligibility) {
        BigDecimal zero=BigDecimal.ZERO.setScale(2);
        var result=manager.calculate(fee,plan,null,enrolledOn,school,null);
        BigDecimal next=result.installments().stream().min(Comparator.comparing(PaymentScheduleCalculator.Installment::dueOn,Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparingInt(PaymentScheduleCalculator.Installment::order)).map(PaymentScheduleCalculator.Installment::amount).orElse(zero);
        BigDecimal expected=result.requiredAtEnrollment().signum()>0?next.min(result.requiredAtEnrollment()):next;
        var terms=plan==null?null:plan.terms();
        return new Option(fee,chargeId,plans,plan==null?null:plan.id(),false,result.gross(),result.discount(),result.net(),zero,result.net(),expected,
            policy(terms),proposal(terms,result.gross(),school),result.installments(),eligibility);
    }
    private String enrollmentType(UUID school,UUID student,UUID year,Enrollment enrollment) {
        return enrollment==null?manager.enrollmentType(school,student,year):schedules.renewal(school,student,enrollment.id(),year)?"RENEWAL":"NEW";
    }

    private static PaymentPlanTerms.PartialPaymentPolicy policy(PaymentPlanTerms terms) {
        return terms==null?PaymentPlanTerms.PartialPaymentPolicy.ALLOWED:terms.partialPaymentPolicy();
    }
    private DiscountProposal proposal(PaymentPlanTerms terms,BigDecimal gross,UUID school) {
        var offer=terms==null?null:terms.discountOffer();
        if(offer==null || offer.validUntil()!=null && manager.today(school).isAfter(offer.validUntil())) { return null; }
        return new DiscountProposal(offer.label(),PaymentScheduleCalculator.offeredDiscount(offer,gross),offer.validUntil(),offer.derogationRequired());
    }

    @Transactional
    public Result collect(UUID school,UUID year,String key,Command command,EmployeeActor actor) {
        access.requireSchool(school,actor);
        requireYear(school,year);
        var student=requireStudent(school,command.studentId());
        if((command.feeId()==null)==(command.otherFee()==null)) { throw new TuitionValidationException("Provide either feeId or otherFee"); }
        // Même ordre de verrouillage que l'inscription : l'année, puis l'élève.
        years.findForUpdate(year,school).orElseThrow(TuitionNotFoundException::new);
        return access.idempotent(school,student.id(),key,List.of("COLLECT",year,command),Result.class,()->{
            var fee=command.otherFee()==null?existingFee(school,year,command):createOtherFee(school,year,student,command,actor);
            var charge=charge(school,year,student,fee,command,actor);
            if(command.applyProposedDiscount()) {
                manager.applyProposedDiscount(charge,schedules.schedule(school,student.id(),charge.id()).orElseThrow(TuitionNotFoundException::new),command.derogationReason(),actor.username());
            }
            var recorded=recorder.recordInstallments(school,student.id(),charge.id(),command.amount(),command.paymentMethodCode(),command.reference(),
                actor.username(),command.installmentOrders(),command.description(),command.derogationReason());
            var schedule=schedules.schedule(school,student.id(),charge.id()).orElseThrow(TuitionNotFoundException::new);
            return new Result(fee.id(),charge.id(),schedule.discountAmount(),recorded.charge().amount(),recorded.totalPaid(),recorded.balance(),recorded.payment());
        });
    }

    /**
     * Rend dus, dès la création de l'élève et sans rien encaisser, les frais configurés qui s'appliquent à lui, quel que soit leur type.
     * Sans classe envisagée, seuls les frais communs à l'école ou propres à l'élève sont connus. Si la classe envisagée change, les
     * frais de l'ancienne classe que rien n'engage sont retirés ; un frais déjà engagé n'est pas doublé par un autre du même type.
     */
    @Transactional
    public int openCharges(UUID school,UUID year,UUID studentId,UUID schoolClassId,EmployeeActor actor) {
        access.requireSchool(school,actor);
        requireYear(school,year);
        var student=requireStudent(school,studentId);
        years.findForUpdate(year,school).orElseThrow(TuitionNotFoundException::new);
        if(enrollment(school,year,studentId).isPresent()) { return 0; }
        if(schoolClassId!=null) { manager.releaseOtherClasses(school,year,studentId,schoolClassId); }
        var charged=new HashSet<UUID>();
        tuition.findChargesForStudentAndYear(school,studentId,year).forEach(charge->charged.add(charge.feeId()));
        var configured=tuition.findFees(school,year);
        var engagedTypes=new HashSet<UUID>();
        if(schoolClassId!=null) {
            configured.stream().filter(fee->charged.contains(fee.id()) && !fee.schoolClassIds().isEmpty() && !fee.schoolClassIds().contains(schoolClassId))
                .map(TuitionFee::feeTypeId).filter(Objects::nonNull).forEach(engagedTypes::add);
        }
        String type=manager.enrollmentType(school,studentId,year);
        var due=configured.stream().filter(fee->fee.enabled() && fee.feeTypeId()!=null && !charged.contains(fee.id()) && applies(fee,studentId,schoolClassId))
            .filter(fee->fee.schoolClassIds().isEmpty() || !engagedTypes.contains(fee.feeTypeId()))
            .filter(fee->!manager.dependsOnEnrollment(fee,studentId,type)).toList();
        // L'échéancier est créé à l'encaissement ou à l'inscription : le modèle reste au choix de l'agent.
        due.forEach(fee->tuition.saveCharge(fee,student));
        return due.size();
    }

    private TuitionFee existingFee(UUID school,UUID year,Command command) {
        return tuition.findFee(command.feeId(),school,year).filter(TuitionFee::enabled)
            .filter(fee->command.feeTypeId().equals(fee.feeTypeId())).orElseThrow(TuitionNotFoundException::new);
    }

    private TuitionFee createOtherFee(UUID school,UUID year,Student student,Command command,EmployeeActor actor) {
        var type=tuition.findFeeType(command.feeTypeId(),school).filter(TuitionFeeType::enabled).orElseThrow(TuitionNotFoundException::new);
        if(!is(type,DefaultTuitionFeeType.OTHER)) { throw new TuitionValidationException("otherFee is reserved for the AUTRES fee type"); }
        if(enrollment(school,year,student.id()).isEmpty()) { throw PaymentRuleException.enrollmentRequired(); }
        var other=command.otherFee();
        if(other.description()==null || other.description().isBlank()) { throw new FeeDescriptionRequiredException(); }
        var period=years.findByIdAndEstablishmentId(year,school).orElseThrow(TuitionNotFoundException::new);
        LocalDate due=other.dueDate()==null?manager.today(school):other.dueDate();
        // Un encaissement peut précéder la rentrée : l'échéance reste bornée par l'année scolaire.
        if(other.dueDate()==null) { due=due.isBefore(period.startsOn())?period.startsOn():due.isAfter(period.endsOn())?period.endsOn():due; }
        var created=fees.createFee(school,year,new CreateTuitionFeeCommand(otherFeeName(school,year,student.id(),other.description().strip()),
            other.amount(),other.currency(),due,type.id(),null,student.id(),null,null,other.description()),actor);
        return created.fee();
    }

    /** Le même achat peut se répéter pour un élève : le rang distingue les frais et leurs reçus. */
    private String otherFeeName(UUID school,UUID year,UUID student,String description) {
        String base=description.length()>110?description.substring(0,110).strip():description;
        Set<String> used=new HashSet<>();
        for(var fee:tuition.findFees(school,year)) { if(student.equals(fee.studentId())) { used.add(fee.name()); } }
        String name=base;
        for(int rank=2;used.contains(name);rank++) { name=base+" ("+rank+")"; }
        return name;
    }

    private StudentFeeCharge charge(UUID school,UUID year,Student student,TuitionFee fee,Command command,EmployeeActor actor) {
        var existing=tuition.findChargesForStudentAndYear(school,student.id(),year).stream().filter(c->c.feeId().equals(fee.id())).findFirst();
        var selection=command.paymentPlanId()==null?null:new EnrollmentFinancialSelection(fee.id(),command.paymentPlanId(),null,false,false,null);
        if(existing.isPresent()) {
            var schedule=manager.ensureLegacy(existing.get(),actor.username());
            if(selection==null || selection.paymentPlanId().equals(schedule.planId())) { return existing.get(); }
            var current=enrollment(school,year,student.id()).orElse(null);
            UUID schoolClass=current!=null?current.schoolClassId():command.schoolClassId()!=null?command.schoolClassId():PaymentScheduleManager.soleClass(fee);
            String type=enrollmentType(school,student.id(),year,current);
            if(manager.replacementPlans(fee,existing.get(),schoolClass,type).stream().noneMatch(plan->plan.id().equals(selection.paymentPlanId()))) {
                throw new TuitionConflictException();
            }
            var approved=manager.deferralApproval(fee,schoolClass,student.id(),type,selection.paymentPlanId(),true,command.derogationReason());
            manager.changePlan(existing.get(),fee,current,schoolClass,type,approved,actor.username());
            return tuition.findCharge(existing.get().id(),school,student.id(),year).orElseThrow(TuitionNotFoundException::new);
        }
        var enrollment=enrollment(school,year,student.id());
        boolean preRegistration=DefaultTuitionFeeType.PRE_REGISTRATION.code().equals(fee.feeTypeCode());
        if(enrollment.isEmpty() && !preRegistration) { throw PaymentRuleException.enrollmentRequired(); }
        UUID classId=enrollment.map(Enrollment::schoolClassId).orElse(command.schoolClassId());
        if(!applies(fee,student.id(),classId)) { throw new TuitionNotFoundException(); }
        // Le motif de dérogation, réservé aux agents habilités, vaut accord du report.
        var approved=enrollment.isPresent()
            ?manager.deferralApproval(fee,enrollment.get(),command.paymentPlanId(),true,command.derogationReason())
            :manager.deferralApproval(fee,classId,student.id(),manager.enrollmentType(school,student.id(),year),command.paymentPlanId(),true,command.derogationReason());
        var charge=tuition.saveCharge(fee,student);
        if(enrollment.isPresent()) { manager.initialize(charge,enrollment.get(),approved,true,actor.username()); }
        else { manager.initializeBeforeEnrollment(charge,classId,approved,actor.username()); }
        // L'échéancier peut avoir modifié le montant (frais récurrent).
        return tuition.findCharge(charge.id(),school,student.id(),year).orElseThrow(TuitionNotFoundException::new);
    }

    private static boolean applies(TuitionFee fee,UUID student,UUID schoolClass) {
        return (fee.studentId()==null || fee.studentId().equals(student))
            && (fee.schoolClassIds().isEmpty() || schoolClass!=null && fee.schoolClassIds().contains(schoolClass));
    }
    private Optional<Enrollment> enrollment(UUID school,UUID year,UUID student) {
        return enrollments.findByEstablishmentIdAndAcademicYearIdAndStudentId(school,year,student).filter(Enrollment::active);
    }
    private void requireYear(UUID school,UUID year) {
        years.findByIdAndEstablishmentId(year,school).filter(AcademicYear::enabled).orElseThrow(TuitionNotFoundException::new);
    }
    private Student requireStudent(UUID school,UUID student) {
        return students.findByIdAndEstablishmentId(student,school).orElseThrow(TuitionNotFoundException::new);
    }
}
