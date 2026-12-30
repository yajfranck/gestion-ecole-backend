package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import com.galactique.gestionecole.employees.application.*;
import com.galactique.gestionecole.enrollments.application.EnrollmentFinancialSelection;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.schoolclasses.domain.*;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.tuition.domain.*;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.*;

@Service
public class PaymentScheduleApplicationService {
    private final PaymentOrderService paymentOrder;
    private final PaymentScheduleRepository repository;
    private final TuitionRepository tuition;
    private final TuitionApplicationService fees;
    private final PaymentScheduleManager manager;
    private final TuitionPaymentRecorder recorder;
    private final EmployeeApplicationService employees;
    private final LicenseApplicationService licenses;
    private final AcademicYearRepository years;
    private final SchoolClassRepository classes;
    private final StudentRepository students;
    private final EstablishmentRepository establishments;
    private final ObjectMapper json;
    private final Clock clock;
    private final com.galactique.gestionecole.enrollments.domain.EnrollmentRepository enrollments;
    private final com.galactique.gestionecole.students.application.StudentStatusService studentStatuses;
    public PaymentScheduleApplicationService(PaymentScheduleRepository repository,TuitionRepository tuition,TuitionApplicationService fees,
        PaymentScheduleManager manager,TuitionPaymentRecorder recorder,EmployeeApplicationService employees,
        LicenseApplicationService licenses,AcademicYearRepository years,SchoolClassRepository classes,
        StudentRepository students,EstablishmentRepository establishments,ObjectMapper json,Clock clock,com.galactique.gestionecole.enrollments.domain.EnrollmentRepository enrollments, PaymentOrderService paymentOrder,
        com.galactique.gestionecole.students.application.StudentStatusService studentStatuses) {
        this.studentStatuses=studentStatuses;this.fees=fees;
        this.repository=repository;this.tuition=tuition;this.manager=manager;this.recorder=recorder;this.employees=employees;
        this.licenses=licenses;this.years=years;this.classes=classes;this.students=students;this.establishments=establishments;
        this.json=json;this.clock=clock;this.enrollments=enrollments;this.paymentOrder=paymentOrder;
    }
    public void requireSchool(UUID school,EmployeeActor actor) {
        try {
            if(employees.findEstablishments(actor).stream().noneMatch(e->e.id().equals(school) && e.enabled())) { throw new TuitionNotFoundException(); }
        } catch(EmployeeAccessDeniedException ex) { throw new TuitionAccessDeniedException(); }
        if(!licenses.canAccessFeature(school,LicenseFeature.TUITION,clock.instant())) { throw new TuitionAccessDeniedException(); }
    }
    private void requireYear(UUID school,UUID year,EmployeeActor actor) {
        requireSchool(school,actor);
        years.findByIdAndEstablishmentId(year,school).filter(AcademicYear::enabled).orElseThrow(TuitionNotFoundException::new);
    }
    private void requireStudent(UUID school,UUID student) {
        students.findByIdAndEstablishmentId(student,school).orElseThrow(TuitionNotFoundException::new);
    }
    @Transactional(readOnly=true) public List<Plan> plans(UUID school,EmployeeActor actor) {
        requireSchool(school,actor); return repository.plans(school);
    }
    @Transactional public Plan createPlan(UUID school,PaymentScheduleCommands.Plan command,EmployeeActor actor) {
        return createPlan(school,command,true,actor);
    }
    /**
     * Un modèle lié à un frais de classes étend ce frais aux classes qu'il désigne en plus, et facture leurs élèves inscrits.
     * {@code mayExtendFee} : l'appelant a le droit de définir des frais ; sinon une telle extension est refusée.
     */
    @Transactional public Plan createPlan(UUID school,PaymentScheduleCommands.Plan command,boolean mayExtendFee,EmployeeActor actor) {
        requireSchool(school,actor);
        establishments.findByIdForUpdate(school).orElseThrow(TuitionNotFoundException::new);
        tuition.findFeeType(command.feeTypeId(),school).orElseThrow(TuitionNotFoundException::new);
        if(command.name()==null || command.name().isBlank() || command.name().strip().length()>120) { invalid("A plan name of at most 120 characters is required"); }
        if(command.enrollmentType()!=null && !Set.of("NEW","RENEWAL").contains(command.enrollmentType())) { invalid("enrollmentType must be NEW or RENEWAL"); }
        if(command.academicYearId()!=null) { years.findByIdAndEstablishmentId(command.academicYearId(),school).filter(AcademicYear::enabled).orElseThrow(TuitionNotFoundException::new); }
        List<UUID> classIds=targets(command.schoolClassIds(),"schoolClassIds"), studentIds=targets(command.studentIds(),"studentIds");
        classIds.forEach(id->classes.findByIdAndEstablishmentId(id,school).orElseThrow(TuitionNotFoundException::new));
        studentIds.forEach(id->requireStudent(school,id));
        if(command.feeId()!=null) {
            if(command.academicYearId()==null) { invalid("academicYearId is required with feeId"); }
            var fee=tuition.findFee(command.feeId(),school,command.academicYearId()).filter(TuitionFee::enabled).orElseThrow(TuitionNotFoundException::new);
            if(!Objects.equals(fee.feeTypeId(),command.feeTypeId())) { invalid("The plan fee type must match the selected fee"); }
            manager.calculate(fee,new Plan(null,school,command.feeTypeId(),command.feeId(),command.academicYearId(),classIds,studentIds,command.enrollmentType(),command.name(),1,null,false,true,command.terms(),clock.instant(),actor.username()),null,manager.today(school),school,null);
        }
        PaymentScheduleCalculator.validateTerms(command.terms());
        int version=1;
        if(command.replacesPlanId()!=null) {
            var old=repository.plan(school,command.replacesPlanId()).orElseThrow(TuitionNotFoundException::new);
            if(!old.enabled() || !Objects.equals(old.feeTypeId(),command.feeTypeId()) || !Objects.equals(old.feeId(),command.feeId())
                || !Objects.equals(old.academicYearId(),command.academicYearId())
                || !Objects.equals(old.enrollmentType(),command.enrollmentType())) { throw new TuitionConflictException(); }
            version=old.version()+1;
            repository.disablePlan(school,old.id());
        }
        if(command.defaultPlan() && repository.plans(school).stream().anyMatch(p->p.enabled() && p.defaultPlan()
            && Objects.equals(p.feeTypeId(),command.feeTypeId()) && Objects.equals(p.feeId(),command.feeId())
            && Objects.equals(p.academicYearId(),command.academicYearId()) && Set.copyOf(p.schoolClassIds()).equals(Set.copyOf(classIds)) && Set.copyOf(p.studentIds()).equals(Set.copyOf(studentIds))
            && Objects.equals(p.enrollmentType(),command.enrollmentType()))) { throw new TuitionConflictException(); }
        var plan=new Plan(UUID.randomUUID(),school,command.feeTypeId(),command.feeId(),command.academicYearId(),classIds,studentIds,
            command.enrollmentType(),command.name().strip(),version,command.replacesPlanId(),command.defaultPlan(),true,command.terms(),clock.instant(),actor.username());
        repository.savePlan(plan);
        // Après l'enregistrement : les nouvelles créances suivent ce modèle.
        if(command.feeId()!=null) { extendFee(school,command,classIds,mayExtendFee,actor); }
        return plan;
    }
    private void extendFee(UUID school,PaymentScheduleCommands.Plan command,List<UUID> classIds,boolean allowed,EmployeeActor actor) {
        var fee=tuition.findFee(command.feeId(),school,command.academicYearId()).orElseThrow(TuitionNotFoundException::new);
        if(fee.studentId()!=null || fee.schoolClassIds().isEmpty()) { return; }
        var added=classIds.stream().filter(id->!fee.schoolClassIds().contains(id)).toList();
        if(added.isEmpty()) { return; }
        if(!allowed) { throw new TuitionAccessDeniedException(); }
        fees.addFeeClasses(school,command.academicYearId(),fee.id(),added,null,actor);
    }
    private static List<UUID> targets(List<UUID> ids,String field) {
        if(ids==null) { return List.of(); }
        if(ids.stream().anyMatch(Objects::isNull) || new HashSet<>(ids).size()!=ids.size()) { invalid(field+" must contain unique non-null IDs"); }
        return List.copyOf(ids);
    }
    @Transactional public void disablePlan(UUID school,UUID id,EmployeeActor actor) {
        requireSchool(school,actor); establishments.findByIdForUpdate(school).orElseThrow(TuitionNotFoundException::new);
        repository.plan(school,id).filter(Plan::enabled).orElseThrow(TuitionNotFoundException::new); repository.disablePlan(school,id);
    }
    public record FeePreview(TuitionFee fee,List<Plan> allowedPlans,UUID selectedPlanId,PaymentScheduleCalculator.Result calculation,boolean approvalRequired,boolean selectionRequired,boolean locked) { }
    public record EnrollmentPreview(UUID studentId,UUID academicYearId,List<FeePreview> fees) { }
    @Transactional(readOnly=true) public EnrollmentPreview preview(UUID school,UUID year,PaymentScheduleCommands.Preview command,EmployeeActor actor) {
        requireYear(school,year,actor);
        // Élève pas encore enregistré : un identifiant sans dossier ne trouve ni créance ni inscription antérieure.
        UUID student=command.studentId()==null?new UUID(0,0):command.studentId();
        if(command.studentId()!=null) { requireStudent(school,student); }
        classes.findByIdAndEstablishmentId(command.schoolClassId(),school).orElseThrow(TuitionNotFoundException::new);
        var selections=selectionMap(command.financialSelections());
        String type=repository.renewal(school,student,new UUID(0,0),year)?"RENEWAL":"NEW";
        List<FeePreview> result=new ArrayList<>();
        var existingCharges=tuition.findChargesForStudentAndYear(school,student,year).stream()
            .collect(Collectors.toMap(StudentFeeCharge::feeId,charge->charge));
        var reopened=repository.closedByEnrollmentCancellation(school,existingCharges.values().stream().map(StudentFeeCharge::id).toList());
        for(var fee:tuition.findFees(school,year)) {
            if(!fee.enabled() || fee.studentId()!=null && !fee.studentId().equals(student)
                || !fee.schoolClassIds().isEmpty() && !fee.schoolClassIds().contains(command.schoolClassId())) { continue; }
            var selection=selections.remove(fee.id());
            var existingCharge=existingCharges.get(fee.id());
            // Une créance fermée par une annulation sera recalculée à la réinscription.
            var frozen=existingCharge==null || reopened.contains(existingCharge.id())?Optional.<Schedule>empty():repository.schedule(school,student,existingCharge.id());
            if(frozen.isPresent()) {
                manager.validateExistingSelection(frozen.get(),selection);
                var items=repository.installments(school,student,existingCharge.id()).stream()
                    .filter(item->item.amount().signum()>0).map(item->new PaymentScheduleCalculator.Installment(item.order(),item.label(),item.amount(),
                        item.dueOn(),item.graceEndsOn(),item.requiredAtEnrollment(),item.dateRule()==null?
                            new PaymentPlanTerms.DateRule(PaymentPlanTerms.Anchor.FIXED,item.dueOn(),null):item.dateRule(),item.deposit())).toList();
                var calculation=new PaymentScheduleCalculator.Result(frozen.get().grossAmount(),frozen.get().discountAmount(),existingCharge.amount(),frozen.get().minimumAtEnrollment(),items);
                var appliedPlan=frozen.get().planId()==null?List.<Plan>of():repository.plan(school,frozen.get().planId()).stream().toList();
                result.add(new FeePreview(fee,appliedPlan,frozen.get().planId(),calculation,false,false,true));
                continue;
            }
            var allowedPlans=manager.applicablePlans(school,fee,command.schoolClassId(),student,type);
            boolean selectionRequired=(selection==null || selection.paymentPlanId()==null) && manager.selectionRequired(allowedPlans,student);
            Plan plan=selectionRequired?null:manager.choosePlan(school,fee,command.schoolClassId(),student,type,selection,true);
            var calculation=selectionRequired?null:manager.calculate(fee,plan,selection,manager.today(school),school,null);
            result.add(new FeePreview(fee,allowedPlans,plan==null?null:plan.id(),calculation,
                plan!=null && plan.terms().deferralApprovalRequired() && calculation.requiredAtEnrollment().compareTo(calculation.net())<0,selectionRequired,false));
        }
        if(!selections.isEmpty()) { throw new TuitionNotFoundException(); }
        return new EnrollmentPreview(command.studentId(),year,List.copyOf(result));
    }
    public static Map<UUID,EnrollmentFinancialSelection> selectionMap(List<EnrollmentFinancialSelection> inputs) {
        Map<UUID,EnrollmentFinancialSelection> map=new LinkedHashMap<>();
        if(inputs!=null) {
            if(inputs.size()>100) { invalid("At most 100 financial selections are allowed"); }
            for(var selection:inputs) {
                if(selection==null || selection.feeId()==null || map.putIfAbsent(selection.feeId(),selection)!=null) { invalid("Financial fee selections must be non-null and unique"); }
                if(selection.requiresOverride()) { PaymentScheduleManager.requireReason(selection.reason()); }
            }
        }
        return map;
    }
    public record ScheduleView(Schedule schedule,String name,String currency,BigDecimal netAmount,BigDecimal paid,BigDecimal remaining,
        BigDecimal currentlyDue,BigDecimal futureAmount,List<Installment> installments,LocalDate asOf,PaymentOrder.Eligibility paymentEligibility) { }
    public ScheduleView view(StudentFeeCharge charge) {
        return view(charge,paymentOrder.eligibility(charge));
    }
    private ScheduleView view(StudentFeeCharge charge,PaymentOrder.Eligibility eligibility) {
        var schedule=repository.schedule(charge.establishmentId(),charge.studentId(),charge.id()).orElseThrow(TuitionNotFoundException::new);
        var items=repository.installments(charge.establishmentId(),charge.studentId(),charge.id());
        LocalDate today=manager.today(charge.establishmentId());
        BigDecimal paid=tuition.sumPayments(charge.id());
        BigDecimal currentlyDue=items.stream().filter(i->i.dueOn()!=null && !i.dueOn().isAfter(today)).map(Installment::balance).reduce(BigDecimal.ZERO,BigDecimal::add);
        return new ScheduleView(schedule,charge.name(),charge.currency(),charge.amount(),paid,charge.amount().subtract(paid),currentlyDue,
            charge.amount().subtract(paid).subtract(currentlyDue),items,today,eligibility);
    }
    public record CurrencySummary(String currency,BigDecimal gross,BigDecimal discount,BigDecimal net,BigDecimal paid,
        BigDecimal remaining,BigDecimal currentlyDue,BigDecimal futureAmount,BigDecimal credit) { }
    public record StudentSummary(UUID studentId,UUID academicYearId,List<ScheduleView> schedules,List<CurrencySummary> totals,
        List<TuitionPayment> payments,List<Reversal> reversals,List<Credit> credits) {
        public Map<UUID,BigDecimal> reversedByPayment() {
            return reversals.stream().collect(Collectors.toMap(Reversal::paymentId,Reversal::amount,BigDecimal::add));
        }
    }
    @Transactional(readOnly=true) public StudentSummary summary(UUID school,UUID year,UUID student,EmployeeActor actor) {
        requireYear(school,year,actor);requireStudent(school,student);
        var charges=paymentOrder.ordered(tuition.findChargesForStudentAndYear(school,student,year));
        var eligibility=paymentOrder.eligibilities(charges);
        List<ScheduleView> views=charges.stream().map(charge->view(charge,eligibility.get(charge.id()))).toList();
        var credits=repository.credits(school,student);
        Set<String> currencies=new TreeSet<>(); charges.forEach(c->currencies.add(c.currency()));credits.forEach(c->currencies.add(c.currency()));
        List<CurrencySummary> totals=new ArrayList<>();
        for(String currency:currencies) {
            var ids=charges.stream().filter(c->c.currency().equals(currency)).map(StudentFeeCharge::id).collect(Collectors.toSet());
            var subset=views.stream().filter(v->ids.contains(v.schedule().chargeId())).toList();
            totals.add(new CurrencySummary(currency,sum(subset.stream().map(v->v.schedule().grossAmount()).toList()),
                sum(subset.stream().map(v->v.schedule().discountAmount()).toList()),sum(subset.stream().map(ScheduleView::netAmount).toList()),
                sum(subset.stream().map(ScheduleView::paid).toList()),sum(subset.stream().map(ScheduleView::remaining).toList()),
                sum(subset.stream().map(ScheduleView::currentlyDue).toList()),sum(subset.stream().map(ScheduleView::futureAmount).toList()),
                sum(credits.stream().filter(c->c.currency().equals(currency)).map(Credit::amount).toList())));
        }
        Set<UUID> chargeIds=charges.stream().map(StudentFeeCharge::id).collect(Collectors.toSet());
        return new StudentSummary(student,year,views,List.copyOf(totals),tuition.findPaymentsForCharges(List.copyOf(chargeIds)),
            repository.reversals(school,student).stream().filter(r->chargeIds.contains(r.chargeId())).toList(),credits);
    }
    private static BigDecimal sum(List<BigDecimal> values) { return values.stream().reduce(BigDecimal.ZERO.setScale(2),BigDecimal::add); }
    @Transactional public BatchResult batch(UUID school,UUID year,UUID student,String key,PaymentScheduleCommands.Batch command,EmployeeActor actor) {
        requireYear(school,year,actor);requireStudent(school,student);
        return idempotent(school,student,key,List.of("BATCH",year,command),BatchResult.class,()->recordBatch(school,year,student,command,actor));
    }
    public record BatchResult(UUID id,String receiptNumber,BigDecimal receivedAmount,BigDecimal appliedAmount,
        BigDecimal creditedAmount,String currency,boolean fromCredit,List<TuitionPayment> payments) { }
    private BatchResult recordBatch(UUID school,UUID year,UUID student,PaymentScheduleCommands.Batch command,EmployeeActor actor) {
        BigDecimal amount=PaymentScheduleCalculator.money(command.amount());
        if(!command.useCredit()) { TuitionPaymentRecorder.validateDescription(command.paymentMethodCode(),command.description()); }
        if(amount.signum()<=0 || command.currency()==null || !command.currency().matches("[A-Za-z]{3}")) { invalid("A positive amount and currency are required"); }
        String currency=command.currency().toUpperCase(Locale.ROOT);
        var charges=tuition.findChargesForStudentAndYear(school,student,year).stream().filter(c->c.currency().equals(currency))
            .sorted(Comparator.comparing(StudentFeeCharge::id)).toList();
        for(var charge:charges) {
            tuition.findChargeForUpdate(charge.id(),school,student).orElseThrow(TuitionNotFoundException::new);
            manager.ensureLegacy(charge,actor.username());
        }
        if(command.useCredit()) {
            BigDecimal available=sum(repository.credits(school,student).stream().filter(c->c.currency().equals(currency)).map(Credit::amount).toList());
            if(amount.compareTo(available)>0) { throw new TuitionConflictException(); }
        } else if(command.paymentMethodCode()==null || tuition.findPaymentMethods(school).stream().noneMatch(m->m.code().equalsIgnoreCase(command.paymentMethodCode()))) {
            invalid("An enabled payment method is required");
        }
        List<Installment> all=new ArrayList<>();
        for(var charge:charges) { all.addAll(repository.installments(school,student,charge.id())); }
        all=all.stream().filter(i->i.lifecycle().equals("ACTIVE") && i.balance().signum()>0)
            .sorted(Comparator.comparing(Installment::dueOn,Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Installment::id)).toList();
        var orderConfig=paymentOrder.configuration(school);
        Map<UUID,Integer> priorities=new HashMap<>();
        charges.forEach(c->priorities.put(c.id(),paymentOrder.chargePriority(orderConfig,c)));
        if(orderConfig.enabled()) { all=all.stream().sorted(Comparator.comparingInt((Installment i)->priorities.get(i.chargeId()))
            .thenComparing(Installment::dueOn,Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Installment::id)).toList(); }
        Map<UUID,List<PaymentScheduleManager.AllocationInput>> byCharge=new LinkedHashMap<>();
        BigDecimal remaining=amount;
        if(command.allocations()!=null && !command.allocations().isEmpty()) {
            Set<UUID> ids=new HashSet<>();
            for(var input:command.allocations()) {
                if(input==null || !ids.add(input.installmentId())) { invalid("Installment IDs must be unique"); }
                var item=all.stream().filter(i->i.id().equals(input.installmentId())).findFirst().orElseThrow(TuitionNotFoundException::new);
                BigDecimal part=PaymentScheduleCalculator.money(input.amount());
                if(part.signum()<=0 || part.compareTo(item.balance())>0 || part.compareTo(remaining)>0) { throw new TuitionConflictException(); }
                byCharge.computeIfAbsent(item.chargeId(),id->new ArrayList<>()).add(new PaymentScheduleManager.AllocationInput(item.id(),part));
                remaining=remaining.subtract(part);
            }
        } else {
            for(var item:all) {
                BigDecimal part=remaining.min(item.balance());
                if(part.signum()>0) { byCharge.computeIfAbsent(item.chargeId(),id->new ArrayList<>()).add(new PaymentScheduleManager.AllocationInput(item.id(),part));remaining=remaining.subtract(part); }
                if(remaining.signum()==0) { break; }
            }
        }
        if(remaining.signum()>0 && (!command.acceptOverpayment() || command.useCredit())) { throw new TuitionConflictException(); }
        String receipt=String.format(Locale.ROOT,"BAT-%08d",tuition.nextReceiptNumber());
        List<TuitionPayment> payments=new ArrayList<>();
        var entries=new ArrayList<>(byCharge.entrySet());
        if(orderConfig.enabled()) { entries.sort(Comparator.comparingInt(e->priorities.get(e.getKey()))); }
        for(var entry:entries) {
            BigDecimal part=sum(entry.getValue().stream().map(PaymentScheduleManager.AllocationInput::amount).toList());
            var paid=command.useCredit()?recorder.recordCredit(school,student,entry.getKey(),part,command.reference(),actor.username(),entry.getValue())
                :recorder.record(school,student,entry.getKey(),part,command.paymentMethodCode(),command.reference(),actor.username(),entry.getValue(),command.description(),command.derogationReason());
            payments.add(paid.payment());
        }
        if(command.useCredit()) { repository.credit(new Credit(UUID.randomUUID(),school,student,currency,amount.negate(),"APPLY",receipt,"Credit applied to payment schedules",actor.username(),clock.instant())); }
        if(remaining.signum()>0) {
            var deposit=new Credit(UUID.randomUUID(),school,student,currency,remaining,"DEPOSIT",receipt,"Explicitly accepted overpayment",actor.username(),clock.instant());
            repository.credit(deposit);
            // La clôture de caisse doit savoir dans quel moyen de paiement l'argent est entré.
            repository.creditPaymentMethod(deposit.id(),command.paymentMethodCode().toUpperCase(Locale.ROOT));
        }
        return new BatchResult(UUID.randomUUID(),receipt,amount,amount.subtract(remaining),remaining,currency,command.useCredit(),List.copyOf(payments));
    }
    <T> T idempotent(UUID school,UUID student,String key,Object request,Class<T> resultType,Supplier<T> action) {
        if(key==null || key.isBlank() || key.length()>100) { invalid("An Idempotency-Key of at most 100 characters is required"); }
        repository.lockStudent(school,student);
        String hash;
        try { hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(request).getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
        var previous=repository.operation(school,key);
        if(previous.isPresent()) {
            if(!previous.get().studentId().equals(student) || !previous.get().requestHash().equals(hash)) { throw new TuitionConflictException(); }
            return json.readValue(previous.get().responseJson(),resultType);
        }
        T result=action.get();
        repository.operation(UUID.randomUUID(),school,student,key,hash,json.writeValueAsString(result),resultType.getSimpleName(),clock.instant());
        return result;
    }
    private static void invalid(String message) { throw new TuitionValidationException(message); }
    @Transactional public ScheduleView adjust(UUID school,UUID year,UUID student,UUID chargeId,String key,
        PaymentScheduleCommands.Adjustment command,EmployeeActor actor) {
        requireYear(school,year,actor);requireStudent(school,student);
        return idempotent(school,student,key,List.of("ADJUST",year,chargeId,command),ScheduleView.class,()->{
            var charge=tuition.findCharge(chargeId,school,student,year).orElseThrow(TuitionNotFoundException::new);
            tuition.findChargeForUpdate(chargeId,school,student).orElseThrow(TuitionNotFoundException::new);
            var schedule=manager.ensureLegacy(charge,actor.username());
            String reason=PaymentScheduleManager.requireReason(command.reason());
            if(!schedule.lifecycle().equals("ACTIVE")) { throw new TuitionConflictException(); }
            var before=repository.installments(school,student,chargeId);
            BigDecimal paid=tuition.sumPayments(chargeId);
            switch(command.kind()) {
                case DEFER -> {
                    var item=before.stream().filter(i->i.id().equals(command.installmentId()) && i.lifecycle().equals("ACTIVE") && i.balance().signum()>0).findFirst().orElseThrow(TuitionNotFoundException::new);
                    if(command.dueOn()==null || item.dueOn()!=null && command.dueOn().isBefore(item.dueOn())) { invalid("A deferral date cannot precede the previous due date"); }
                    int grace=command.graceDays()==null?0:command.graceDays();
                    if(grace<0 || grace>365) { invalid("Grace days must be between 0 and 365"); }
                    repository.updateInstallment(item.id(),item.amount(),command.dueOn(),command.dueOn().plusDays(grace),item.lifecycle(),true,item.settledAt());
                }
                case RESCHEDULE -> {
                    if(command.installments()==null || command.installments().isEmpty() || command.installments().size()>500) { invalid("Provide between 1 and 500 replacement installments"); }
                    BigDecimal remaining=charge.amount().subtract(paid);
                    BigDecimal replacement=sum(command.installments().stream().map(PaymentScheduleCommands.Item::amount).toList());
                    if(remaining.signum()<=0 || replacement.compareTo(remaining)!=0) { throw new TuitionConflictException(); }
                    for(var item:before) {
                        if(item.lifecycle().equals("ACTIVE") && item.balance().signum()>0) {
                            repository.updateInstallment(item.id(),item.paid(),item.dueOn(),item.graceEndsOn(),"RESCHEDULED",item.deferred(),item.paid().signum()>0?clock.instant():null);
                        }
                    }
                    int order=before.stream().mapToInt(Installment::order).max().orElse(-1)+1;
                    for(var item:command.installments()) {
                        if(item.label()==null || item.label().isBlank() || item.label().length()>120 || item.dueOn()==null || item.graceDays()<0 || item.graceDays()>365
                            || PaymentScheduleCalculator.money(item.amount()).signum()<=0) { invalid("Invalid replacement installment"); }
                        manager.insert(schedule,new PaymentScheduleCalculator.Installment(order++,item.label().strip(),item.amount(),item.dueOn(),
                            item.dueOn().plusDays(item.graceDays()),false,new PaymentPlanTerms.DateRule(PaymentPlanTerms.Anchor.FIXED,item.dueOn(),null),false));
                    }
                }
                case DISCOUNT,WAIVE,CANCEL -> {
                    BigDecimal net;
                    if(command.kind()==PaymentScheduleCommands.AdjustmentKind.DISCOUNT) {
                        BigDecimal discount=PaymentScheduleCalculator.money(command.discountAmount());
                        if(discount.compareTo(schedule.discountAmount())<0 || discount.compareTo(schedule.grossAmount())>0) { invalid("A discount cannot increase a previously discounted debt or exceed the gross amount"); }
                        net=schedule.grossAmount().subtract(discount);
                    } else { net=paid; }
                    if(net.compareTo(paid)<0 || net.compareTo(charge.amount())>0) { throw new TuitionConflictException(); }
                    BigDecimal reduction=charge.amount().subtract(net);
                    manager.reduceBalance(charge,before,reduction,command.kind()==PaymentScheduleCommands.AdjustmentKind.CANCEL?"CANCELLED":"WAIVED");
                    tuition.updateChargeAmount(chargeId,net);
                    String lifecycle=command.kind()==PaymentScheduleCommands.AdjustmentKind.DISCOUNT?"ACTIVE":command.kind()==PaymentScheduleCommands.AdjustmentKind.CANCEL?"CANCELLED":"WAIVED";
                    repository.updateSchedule(chargeId,schedule.grossAmount().subtract(net),schedule.minimumAtEnrollment().min(net),lifecycle);
                }
            }
            manager.audit(schedule,command.kind().name(),reason,before,repository.installments(school,student,chargeId),actor.username());
            return view(tuition.findCharge(chargeId,school,student,year).orElseThrow(TuitionNotFoundException::new));
        });
    }
    @Transactional public Reversal reverse(UUID school,UUID year,UUID paymentId,String key,PaymentScheduleCommands.Reverse command,EmployeeActor actor) {
        requireYear(school,year,actor);
        var payment=tuition.findPayment(paymentId,school,year).orElseThrow(TuitionNotFoundException::new);
        return idempotent(school,payment.studentId(),key,List.of("REVERSE",year,paymentId,command),Reversal.class,()->{
            var charge=tuition.findChargeForUpdate(payment.chargeId(),school,payment.studentId()).orElseThrow(TuitionNotFoundException::new);
            var schedule=manager.ensureLegacy(charge,actor.username());
            var before=repository.installments(school,payment.studentId(),charge.id());
            BigDecimal amount=PaymentScheduleCalculator.money(command.amount());
            BigDecimal alreadyReversed=sum(repository.reversals(school,payment.studentId()).stream().filter(r->r.paymentId().equals(paymentId)).map(Reversal::amount).toList());
            if(amount.signum()<=0 || amount.compareTo(payment.amount().subtract(alreadyReversed))>0) { throw new TuitionConflictException(); }
            String reason=PaymentScheduleManager.requireReason(command.reason());
            var reversal=new Reversal(UUID.randomUUID(),paymentId,charge.id(),school,payment.studentId(),amount,command.kind().name(),reason,actor.username(),clock.instant());
            repository.saveReversal(reversal);
            BigDecimal remaining=amount;
            for(var allocation:repository.allocations(school,paymentId)) {
                BigDecimal part=remaining.min(allocation.amount().subtract(allocation.reversed()));
                if(part.signum()>0) { repository.reverseAllocation(reversal.id(),allocation.id(),part);remaining=remaining.subtract(part); }
                if(remaining.signum()==0) { break; }
            }
            if(remaining.signum()!=0) { throw new TuitionConflictException(); }
            if(payment.paymentMethodCode().equals("CREDIT_BALANCE")) {
                repository.credit(new Credit(UUID.randomUUID(),school,payment.studentId(),payment.currency(),amount,"DEPOSIT",payment.receiptNumber(),reason,actor.username(),clock.instant()));
            }
            // Cancelled/waived/rescheduled installments must not resurrect cancelled debt when refunded.
            for(var item:repository.installments(school,payment.studentId(),charge.id())) {
                boolean closed=!schedule.lifecycle().equals("ACTIVE");
                if((closed || !item.lifecycle().equals("ACTIVE")) && item.amount().compareTo(item.paid())>0) {
                    // Une échéance soldée avant l'annulation reste active : son remboursement ne doit pas recréer de dette.
                    repository.updateInstallment(item.id(),item.paid(),item.dueOn(),item.graceEndsOn(),
                        closed && item.lifecycle().equals("ACTIVE")?schedule.lifecycle():item.lifecycle(),item.deferred(),item.paid().signum()>0?item.settledAt():null);
                    BigDecimal release=item.amount().subtract(item.paid());
                    if(schedule.lifecycle().equals("ACTIVE")) {
                        // A refund of a paid portion of a previous schedule reopens the same amount in the current schedule.
                        manager.insert(schedule,new PaymentScheduleCalculator.Installment(10000+before.size(),"Solde après remboursement",release,manager.today(school),manager.today(school),false,
                            new PaymentPlanTerms.DateRule(PaymentPlanTerms.Anchor.FIXED,manager.today(school),null),false));
                    }
                }
            }
            if(!schedule.lifecycle().equals("ACTIVE")) {
                BigDecimal newNet=tuition.sumPayments(charge.id());
                tuition.updateChargeAmount(charge.id(),newNet);
                repository.updateSchedule(charge.id(),schedule.grossAmount().subtract(newNet),BigDecimal.ZERO,schedule.lifecycle());
            }
            manager.refreshDatesAndSettlement(school,payment.studentId(),charge.id());
            manager.audit(schedule,command.kind().name(),reason,before,repository.installments(school,payment.studentId(),charge.id()),actor.username());
            return reversal;
        });
    }
    @Transactional public Credit refundCredit(UUID school,UUID student,String key,String currency,BigDecimal requested,String reason,EmployeeActor actor) {
        requireSchool(school,actor);requireStudent(school,student);
        return idempotent(school,student,key,List.of("REFUND_CREDIT",currency,requested,reason),Credit.class,()->{
            BigDecimal amount=PaymentScheduleCalculator.money(requested);
            BigDecimal available=sum(repository.credits(school,student).stream().filter(c->c.currency().equals(currency)).map(Credit::amount).toList());
            if(amount.signum()<=0 || amount.compareTo(available)>0) { throw new TuitionConflictException(); }
            var entry=new Credit(UUID.randomUUID(),school,student,currency,amount.negate(),"REFUND",
                String.format(Locale.ROOT,"CRF-%08d",tuition.nextReceiptNumber()),PaymentScheduleManager.requireReason(reason),actor.username(),clock.instant());
            repository.credit(entry);return entry;
        });
    }
    @Transactional(readOnly=true) public List<Installment> installments(UUID school,UUID year,Filter filter,EmployeeActor actor) {
        requireYear(school,year,actor);
        validatePage(filter.page(),filter.size());
        if(filter.from()!=null && filter.to()!=null && filter.to().isBefore(filter.from())) { invalid("Invalid date range"); }
        return repository.installments(school,year,filter);
    }
    @Transactional(readOnly=true) public List<Event> events(UUID school,UUID year,UUID student,UUID charge,EmployeeActor actor) {
        requireYear(school,year,actor);requireStudent(school,student);
        tuition.findCharge(charge,school,student,year).orElseThrow(TuitionNotFoundException::new);
        return repository.events(school,student,charge);
    }
    @Transactional(readOnly=true) public ReminderSettings reminderSettings(UUID school,EmployeeActor actor) {
        requireSchool(school,actor);return repository.reminderSettings(school);
    }
    @Transactional public ReminderSettings reminders(UUID school,boolean enabled,int before,int repeat,String zone,EmployeeActor actor) {
        requireSchool(school,actor);
        if(before<0 || before>90 || repeat<1 || repeat>365 || zone==null || zone.length()>60) { invalid("Invalid reminder settings"); }
        try { java.time.ZoneId.of(zone); } catch(java.time.DateTimeException ex) { invalid("Invalid timezone"); }
        establishments.findByIdForUpdate(school).orElseThrow(TuitionNotFoundException::new);
        var settings=new ReminderSettings(school,enabled,before,repeat,zone);
        repository.saveReminderSettings(settings,actor.username(),clock.instant());return settings;
    }
    @Transactional(readOnly=true) public List<Notification> notifications(UUID school,int page,int size,EmployeeActor actor) {
        requireSchool(school,actor);validatePage(page,size);return repository.notifications(school,page,size);
    }
    @Transactional(readOnly=true) public List<Notification> guardianNotifications(UUID student,int page,int size,EmployeeActor actor) {
        validatePage(page,size);
        // Écoles filtrées avant la pagination : une page n'est jamais amputée par une école fermée au portail ou aux frais.
        var schools=repository.guardianSchools(actor.username()).stream()
            .filter(school->licenses.canAccessFeature(school,LicenseFeature.PARENT_PORTAL,clock.instant())
                && licenses.canAccessFeature(school,LicenseFeature.TUITION,clock.instant())).toList();
        return repository.guardianNotifications(actor.username(),schools,student,page,size);
    }
    private static void validatePage(int page,int size) { if(page<0 || size<1 || size>100) { invalid("page must be non-negative and size between 1 and 100"); } }
    public record EnrollmentCancellation(com.galactique.gestionecole.enrollments.domain.Enrollment enrollment,List<ScheduleView> schedules) { }
    @Transactional public EnrollmentCancellation cancelEnrollment(UUID school,UUID year,UUID enrollmentId,String key,String reason,EmployeeActor actor) {
        requireYear(school,year,actor);
        var enrollment=enrollments.findById(school,year,enrollmentId).orElseThrow(TuitionNotFoundException::new);
        // Enrollment creation also locks the year before the student.
        years.findForUpdate(year,school).orElseThrow(TuitionNotFoundException::new);
        return idempotent(school,enrollment.studentId(),key,List.of("CANCEL_ENROLLMENT",year,enrollmentId,reason),EnrollmentCancellation.class,()->{
            years.findForUpdate(year,school).orElseThrow(TuitionNotFoundException::new);
            classes.findForUpdate(enrollment.schoolClassId(),school).orElseThrow(TuitionNotFoundException::new);
            enrollments.findActiveForUpdate(school,year,enrollmentId).orElseThrow(TuitionConflictException::new);
            String justification=PaymentScheduleManager.requireReason(reason);
            List<ScheduleView> schedules=new ArrayList<>();
            for(var charge:tuition.findChargesForStudentAndYear(school,enrollment.studentId(),year).stream().sorted(Comparator.comparing(StudentFeeCharge::id)).toList()) {
                var schedule=repository.schedule(school,enrollment.studentId(),charge.id());
                if(schedule.isPresent() && !schedule.get().lifecycle().equals("ACTIVE")) { continue; }
                schedules.add(adjust(school,year,enrollment.studentId(),charge.id(),"cancel-"+enrollmentId+"-"+charge.id(),
                    new PaymentScheduleCommands.Adjustment(PaymentScheduleCommands.AdjustmentKind.CANCEL,null,null,null,null,List.of(),justification),actor));
            }
            var cancelled=enrollments.cancel(enrollment,clock.instant(),actor.username(),justification);
            studentStatuses.enrollmentCancelled(school,enrollment.studentId(),actor.username());
            return new EnrollmentCancellation(cancelled,List.copyOf(schedules));
        });
    }

    @Transactional public TuitionPayment singlePayment(UUID school,UUID year,UUID student,UUID charge,String key,
        BigDecimal amount,String method,String reference,EmployeeActor actor) {
        return singlePayment(school,year,student,charge,key,amount,method,reference,null,actor);
    }
    @Transactional public TuitionPayment singlePayment(UUID school,UUID year,UUID student,UUID charge,String key,
        BigDecimal amount,String method,String reference,String description,EmployeeActor actor) {
        return singlePayment(school,year,student,charge,key,amount,method,reference,description,null,actor);
    }
    @Transactional public TuitionPayment singlePayment(UUID school,UUID year,UUID student,UUID charge,String key,
        BigDecimal amount,String method,String reference,String description,String derogationReason,EmployeeActor actor) {
        requireYear(school,year,actor);requireStudent(school,student);
        var payload=new ArrayList<Object>(Arrays.asList("SINGLE_PAYMENT",year,charge,amount,method,reference));
        if(description!=null) { payload.add(description); }
        if(derogationReason!=null) { payload.add(Map.of("derogationReason",derogationReason)); }
        return idempotent(school,student,key,payload,TuitionPayment.class,()->{
            tuition.findCharge(charge,school,student,year).orElseThrow(TuitionNotFoundException::new);
            return recorder.record(school,student,charge,amount,method,reference,actor.username(),List.of(),description,derogationReason).payment();
        });
    }

}
