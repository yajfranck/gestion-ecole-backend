package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.domain.Employee;
import com.galactique.gestionecole.employees.domain.EmployeeRepository;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClassRepository;
import com.galactique.gestionecole.shared.DisplayMoney;
import com.galactique.gestionecole.shared.ResultPage;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.tuition.domain.*;
import com.galactique.gestionecole.tuition.domain.PaymentChange.*;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.*;

/**
 * Double validation des opérations financières sensibles de la caisse. La demande conserve la commande complète ; rien
 * n'est modifié avant l'accord d'une autre personne, sauf si l'établissement a désactivé la double validation.
 */
@Service
public class PaymentChangeService {
    public record Adjustment(UUID academicYearId,UUID studentId,UUID chargeId,PaymentScheduleCommands.Adjustment command) { }
    public record Reversal(UUID academicYearId,UUID paymentId,PaymentScheduleCommands.Reverse command) { }
    public record CreditRefund(UUID studentId,String currency,BigDecimal amount,String reason) { }
    public record Collection(UUID academicYearId,FeeCollectionService.Command command) { }
    public record SettingsView(boolean approvalRequired,UUID delegateEmployeeId,String delegateName) { }
    private record Draft(Kind kind,String target,String title,List<Detail> details,Object payload,String reason) { }

    private final PaymentChangeRepository changes;
    private final PaymentScheduleApplicationService schedules;
    private final FeeCollectionService collections;
    private final PaymentScheduleRepository scheduleRepository;
    private final TuitionRepository tuition;
    private final StudentRepository students;
    private final SchoolClassRepository classes;
    private final EmployeeRepository employees;
    private final EstablishmentRepository establishments;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public PaymentChangeService(PaymentChangeRepository changes,PaymentScheduleApplicationService schedules,FeeCollectionService collections,
        PaymentScheduleRepository scheduleRepository,TuitionRepository tuition,StudentRepository students,SchoolClassRepository classes,
        EmployeeRepository employees,EstablishmentRepository establishments,ObjectMapper json,Clock clock,PlatformTransactionManager transactions) {
        this.changes=changes;this.schedules=schedules;this.collections=collections;this.scheduleRepository=scheduleRepository;this.tuition=tuition;
        this.students=students;this.classes=classes;this.employees=employees;this.establishments=establishments;this.json=json;this.clock=clock;
        this.transaction=new TransactionTemplate(transactions);
    }

    public PaymentChange requestPlan(UUID school,String key,PaymentScheduleCommands.Plan command,String reason,EmployeeActor actor) {
        schedules.requireSchool(school,actor);
        var previous=replay(school,key,Kind.PAYMENT_PLAN,command,reason,actor);
        if(previous.isPresent()) { return previous.get(); }
        if(command.replacesPlanId()==null) { throw new TuitionValidationException("replacesPlanId is required"); }
        var old=scheduleRepository.plan(school,command.replacesPlanId()).orElseThrow(TuitionNotFoundException::new);
        PaymentScheduleCalculator.validateTerms(command.terms());
        var details=PaymentChangeDescriber.changes(describe(school,old.name(),old.defaultPlan(),old.schoolClassIds(),old.studentIds(),old.terms()),
            describe(school,command.name(),command.defaultPlan(),orEmpty(command.schoolClassIds()),orEmpty(command.studentIds()),command.terms()));
        if(details.isEmpty()) { throw new TuitionValidationException("The proposed model is identical to the current one"); }
        return submit(school,key,new Draft(Kind.PAYMENT_PLAN,"PLAN:"+old.id(),"Modifier le modèle « "+old.name()+" »",details,command,reason),actor);
    }

    public PaymentChange requestAdjustment(UUID school,String key,Adjustment request,EmployeeActor actor) {
        schedules.requireSchool(school,actor);
        var previous=replay(school,key,Kind.ADJUSTMENT,request,request.command().reason(),actor);
        if(previous.isPresent()) { return previous.get(); }
        var charge=tuition.findCharge(request.chargeId(),school,request.studentId(),request.academicYearId()).orElseThrow(TuitionNotFoundException::new);
        var command=request.command();
        BigDecimal balance=charge.amount().subtract(tuition.sumPayments(charge.id()));
        List<Detail> details=new ArrayList<>(List.of(new Detail("Frais",null,charge.name())));
        String action=switch(command.kind()) {
            case DEFER -> {
                var item=scheduleRepository.installments(school,charge.studentId(),charge.id()).stream().filter(i->i.id().equals(command.installmentId()))
                    .findFirst().orElseThrow(TuitionNotFoundException::new);
                details.add(new Detail("Échéance",null,item.label()+" : "+money(item.balance(),charge.currency())));
                details.add(new Detail("Date limite",PaymentChangeDescriber.date(item.dueOn()),PaymentChangeDescriber.date(command.dueOn())));
                details.add(new Detail("Délai de grâce",null,(command.graceDays()==null?0:command.graceDays())+" jours"));
                yield "Reporter une échéance";
            }
            case RESCHEDULE -> {
                details.add(new Detail("Reste dû",null,money(balance,charge.currency())));
                details.add(new Detail("Échéancier",scheduleRepository.installments(school,charge.studentId(),charge.id()).stream()
                    .filter(i->i.lifecycle().equals("ACTIVE") && i.balance().signum()>0)
                    .map(i->i.label()+" "+money(i.balance(),charge.currency())+", le "+PaymentChangeDescriber.date(i.dueOn())).collect(Collectors.joining(" ; ")),
                    command.installments().stream().map(i->i.label()+" "+money(i.amount(),charge.currency())+", le "+PaymentChangeDescriber.date(i.dueOn())
                        +(i.graceDays()>0?", grâce "+i.graceDays()+" jours":"")).collect(Collectors.joining(" ; "))));
                yield "Rééchelonner le solde";
            }
            case DISCOUNT -> {
                var current=scheduleRepository.schedule(school,charge.studentId(),charge.id()).map(Schedule::discountAmount).orElse(BigDecimal.ZERO);
                details.add(new Detail("Remise totale",money(current,charge.currency()),command.discountAmount()==null?"":money(command.discountAmount(),charge.currency())));
                yield "Accorder une remise";
            }
            case WAIVE -> { details.add(new Detail("Reste dû",money(balance,charge.currency()),"exonéré"));yield "Exonérer le solde"; }
            case CANCEL -> { details.add(new Detail("Reste dû",money(balance,charge.currency()),"annulé"));yield "Annuler le solde"; }
        };
        return submit(school,key,new Draft(Kind.ADJUSTMENT,"CHARGE:"+charge.id(),title(action,charge),details,request,command.reason()),actor);
    }

    public PaymentChange requestReversal(UUID school,String key,Reversal request,EmployeeActor actor) {
        schedules.requireSchool(school,actor);
        var previous=replay(school,key,Kind.REVERSAL,request,request.command().reason(),actor);
        if(previous.isPresent()) { return previous.get(); }
        var payment=tuition.findPayment(request.paymentId(),school,request.academicYearId()).orElseThrow(TuitionNotFoundException::new);
        var charge=tuition.findCharge(payment.chargeId(),school,payment.studentId(),request.academicYearId()).orElseThrow(TuitionNotFoundException::new);
        var details=List.of(new Detail("Frais",null,charge.name()),new Detail("Reçu",null,payment.receiptNumber()),
            new Detail("Montant du paiement",null,money(payment.amount(),payment.currency())),
            new Detail("Montant corrigé",null,money(request.command().amount(),payment.currency())));
        String action=request.command().kind()==PaymentScheduleCommands.ReversalKind.VOID?"Annuler un paiement":"Rembourser un paiement";
        return submit(school,key,new Draft(Kind.REVERSAL,"PAYMENT:"+payment.id(),title(action,charge),details,request,request.command().reason()),actor);
    }

    public PaymentChange requestCreditRefund(UUID school,String key,CreditRefund request,EmployeeActor actor) {
        schedules.requireSchool(school,actor);
        var previous=replay(school,key,Kind.CREDIT_REFUND,request,request.reason(),actor);
        if(previous.isPresent()) { return previous.get(); }
        var student=students.findByIdAndEstablishmentId(request.studentId(),school).orElseThrow(TuitionNotFoundException::new);
        BigDecimal available=scheduleRepository.credits(school,student.id()).stream().filter(c->c.currency().equals(request.currency()))
            .map(Credit::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
        if(request.amount().compareTo(available)>0) { throw new TuitionConflictException(); }
        var details=List.of(new Detail("Crédit disponible",null,money(available,request.currency())),new Detail("Montant à rendre",null,money(request.amount(),request.currency())));
        return submit(school,key,new Draft(Kind.CREDIT_REFUND,"CREDIT:"+student.id()+":"+request.currency(),
            "Rembourser un crédit — "+student.firstName()+" "+student.lastName(),details,request,request.reason()),actor);
    }

    /** Versement qui exige une dérogation. Le reçu n'est créé qu'à la validation : aucun numéro n'est consommé avant. */
    public PaymentChange requestCollection(UUID school,String key,Collection request,EmployeeActor actor) {
        var command=request.command();
        schedules.requireSchool(school,actor);
        var previous=replay(school,key,Kind.COLLECTION,request,command.derogationReason(),actor);
        if(previous.isPresent()) { return previous.get(); }
        if(command.feeId()==null || command.otherFee()!=null) { throw new TuitionValidationException("feeId is required"); }
        var form=collections.form(school,request.academicYearId(),command.feeTypeId(),command.studentId(),command.schoolClassId(),command.paymentPlanId(),actor);
        if(form.nextStep()==FeeCollectionService.NextStep.ENROLL_STUDENT) { throw PaymentRuleException.enrollmentRequired(); }
        var option=form.options().stream().filter(o->o.fee().id().equals(command.feeId())).findFirst().orElseThrow(TuitionNotFoundException::new);
        if(option.selectionRequired()) { throw new TuitionValidationException("paymentPlanId is required"); }
        if(option.paymentEligibility()!=null && option.paymentEligibility().blocked()) { throw new PaymentOrderBlockedException(option.paymentEligibility()); }
        String currency=option.fee().currency();
        var proposal=option.discountProposal();
        if(command.applyProposedDiscount() && proposal==null) { throw new TuitionConflictException(); }
        BigDecimal discount=command.applyProposedDiscount()?proposal.amount():BigDecimal.ZERO;
        if(command.amount().compareTo(option.balance().subtract(discount))>0) { throw new TuitionConflictException(); }
        var selection=command.installmentOrders()==null?null:InstallmentSelection.of(InstallmentSelection.afterDiscount(option.installments().stream()
            .map(i->new InstallmentSelection.Line(null,i.order(),i.label(),i.amount(),i.dueOn())).toList(),discount),command.installmentOrders(),command.amount());
        boolean outOfOrder=selection!=null && selection.outOfOrder();
        BigDecimal expected=outOfOrder?selection.expectedAmount():option.expectedAmount();
        if(discount.signum()==0 && command.amount().compareTo(expected)<0
            && option.partialPaymentPolicy()==PaymentPlanTerms.PartialPaymentPolicy.REFUSED) {
            throw PaymentRuleException.partialPaymentRefused(expected,currency);
        }
        String method=tuition.findPaymentMethods(school).stream().filter(m->m.code().equalsIgnoreCase(command.paymentMethodCode())).map(TuitionPaymentMethod::name)
            .findFirst().orElseThrow(()->new TuitionValidationException("The payment method is not enabled for this establishment"));
        TuitionPaymentRecorder.validateDescription(command.paymentMethodCode(),command.description());
        var student=students.findByIdAndEstablishmentId(command.studentId(),school).orElseThrow(TuitionNotFoundException::new);
        List<Detail> details=new ArrayList<>(List.of(new Detail("Frais",null,option.fee().name()),
            new Detail("Montant attendu",null,money(expected,currency)),new Detail("Montant versé",null,money(command.amount(),currency)),
            new Detail("Reste dû",money(option.balance(),currency),money(option.balance().subtract(discount).subtract(command.amount()),currency)),
            new Detail("Moyen de paiement",null,method)));
        if(outOfOrder) {
            details.add(new Detail("Tranches réglées",null,selection.shares().stream().map(s->s.line().label()+" : "+money(s.amount(),currency)).collect(Collectors.joining(" ; "))));
            details.add(new Detail("Tranches précédentes non soldées",null,selection.skipped().stream().map(l->l.label()+" : "+money(l.balance(),currency)).collect(Collectors.joining(" ; "))));
        }
        if(discount.signum()>0) { details.add(new Detail("Remise « "+proposal.label()+" »",null,money(discount,currency))); }
        return submit(school,key,new Draft(Kind.COLLECTION,"COLLECT:"+student.id()+":"+command.feeId(),
            "Encaisser avec dérogation — "+student.firstName()+" "+student.lastName(),details,request,command.derogationReason()),actor);
    }

    private PaymentChange submit(UUID school,String key,Draft draft,EmployeeActor actor) {
        String reason=PaymentScheduleManager.requireReason(draft.reason());
        var change=new PaymentChange(UUID.randomUUID(),school,draft.kind(),Status.PENDING,draft.target(),key,draft.title(),draft.details(),
            json.writeValueAsString(draft.payload()),reason,actor.username(),clock.instant(),null,null,null,null);
        boolean approvalRequired=changes.settings(school).approvalRequired();
        if(approvalRequired) { rehearse(change,actor); }
        return transaction.execute(status->{
            // Le verrou de l'établissement départage deux envois simultanés de la même demande.
            establishments.findByIdForUpdate(school).orElseThrow(TuitionNotFoundException::new);
            var previous=replay(school,key,draft.kind(),draft.payload(),reason,actor);
            if(previous.isPresent()) { return previous.get(); }
            if(changes.existsPending(school,draft.target())) { throw new PaymentChangePendingException(); }
            changes.add(change);
            return approvalRequired?change:apply(change,null,null,actor);
        });
    }
    /** Résultat déjà enregistré pour cette clé ; la même clé ne peut pas servir à une autre demande. */
    private Optional<PaymentChange> replay(UUID school,String key,Kind kind,Object payload,String reason,EmployeeActor actor) {
        if(key==null || key.isBlank() || key.length()>100) { throw new TuitionValidationException("An Idempotency-Key of at most 100 characters is required"); }
        var previous=changes.findByKey(school,key);
        if(previous.isPresent() && (previous.get().kind()!=kind || !previous.get().payloadJson().equals(json.writeValueAsString(payload))
            || !previous.get().reason().equals(PaymentScheduleManager.requireReason(reason)) || !previous.get().requestedBy().equals(actor.username()))) {
            throw new TuitionConflictException();
        }
        return previous;
    }
    /** Exécute puis annule, pour refuser tout de suite une demande inapplicable. Exclut ce qui consommerait un numéro de reçu. */
    private void rehearse(PaymentChange change,EmployeeActor actor) {
        if(change.kind()==Kind.COLLECTION || change.kind()==Kind.CREDIT_REFUND) { return; }
        transaction.executeWithoutResult(status->{ status.setRollbackOnly();execute(change,actor); });
    }

    @Transactional
    public PaymentChange approve(UUID school,UUID id,String comment,EmployeeActor actor) {
        var change=pending(school,id,actor);
        if(change.requestedBy().equalsIgnoreCase(actor.username())) { throw new PaymentChangeSelfApprovalException(); }
        return apply(change,actor,comment,actor);
    }
    @Transactional
    public PaymentChange reject(UUID school,UUID id,String comment,EmployeeActor actor) {
        var change=pending(school,id,actor);
        changes.close(id,Status.REJECTED,actor.username(),clock.instant(),PaymentScheduleManager.requireReason(comment),null);
        return changes.findForUpdate(school,change.id()).orElseThrow(TuitionNotFoundException::new);
    }
    private PaymentChange pending(UUID school,UUID id,EmployeeActor actor) {
        schedules.requireSchool(school,actor);
        var change=changes.findForUpdate(school,id).orElseThrow(TuitionNotFoundException::new);
        if(change.status()!=Status.PENDING) { throw new TuitionConflictException(); }
        return change;
    }
    private PaymentChange apply(PaymentChange change,EmployeeActor reviewer,String comment,EmployeeActor actor) {
        // Le reçu porte le nom de la personne qui a reçu l'argent, pas celui du valideur.
        UUID result=execute(change,change.kind()==Kind.COLLECTION?new EmployeeActor(change.requestedBy()):actor);
        changes.close(change.id(),Status.APPLIED,reviewer==null?null:reviewer.username(),clock.instant(),
            comment==null || comment.isBlank()?null:comment.strip(),result);
        return changes.findForUpdate(change.establishmentId(),change.id()).orElseThrow(TuitionNotFoundException::new);
    }
    private UUID execute(PaymentChange change,EmployeeActor actor) {
        UUID school=change.establishmentId();
        String key="change-"+change.id();
        return switch(change.kind()) {
            case PAYMENT_PLAN -> schedules.createPlan(school,json.readValue(change.payloadJson(),PaymentScheduleCommands.Plan.class),actor).id();
            case ADJUSTMENT -> {
                var request=json.readValue(change.payloadJson(),Adjustment.class);
                schedules.adjust(school,request.academicYearId(),request.studentId(),request.chargeId(),key,request.command(),actor);
                yield request.chargeId();
            }
            case REVERSAL -> {
                var request=json.readValue(change.payloadJson(),Reversal.class);
                yield schedules.reverse(school,request.academicYearId(),request.paymentId(),key,request.command(),actor).id();
            }
            case CREDIT_REFUND -> {
                var request=json.readValue(change.payloadJson(),CreditRefund.class);
                yield schedules.refundCredit(school,request.studentId(),key,request.currency(),request.amount(),request.reason(),actor).id();
            }
            case COLLECTION -> {
                var request=json.readValue(change.payloadJson(),Collection.class);
                yield collections.collect(school,request.academicYearId(),key,request.command(),actor).payment().id();
            }
        };
    }

    /** {@code all} : le valideur voit toutes les demandes, la caisse seulement les siennes. */
    @Transactional(readOnly=true)
    public ResultPage<PaymentChange> search(UUID school,Status status,int page,int size,boolean all,EmployeeActor actor) {
        schedules.requireSchool(school,actor);
        if(!ResultPage.accepts(page,size,null)) { throw new TuitionValidationException("Invalid page or size"); }
        return changes.search(school,all?null:actor.username(),status,page,size);
    }
    @Transactional(readOnly=true)
    public long countPending(UUID school,EmployeeActor actor) {
        schedules.requireSchool(school,actor);return changes.countPending(school,actor.username());
    }
    @Transactional(readOnly=true)
    public SettingsView settings(UUID school,EmployeeActor actor) {
        schedules.requireSchool(school,actor);return view(changes.settings(school));
    }
    @Transactional
    public SettingsView saveSettings(UUID school,boolean approvalRequired,UUID delegateId,EmployeeActor actor) {
        schedules.requireSchool(school,actor);
        establishments.findByIdForUpdate(school).orElseThrow(TuitionNotFoundException::new);
        if(delegateId!=null) {
            var delegate=employees.findById(delegateId).filter(e->e.establishmentId().equals(school)).orElseThrow(TuitionNotFoundException::new);
            if(!delegate.enabled() || delegate.userAccountId()==null) { throw new TuitionValidationException("The delegate must be an active employee with an account"); }
        }
        var settings=new Settings(approvalRequired,delegateId);
        changes.saveSettings(school,settings,actor.username(),clock.instant());
        return view(settings);
    }
    private SettingsView view(Settings settings) {
        String name=settings.delegateEmployeeId()==null?null:employees.findById(settings.delegateEmployeeId()).filter(Employee::enabled)
            .map(e->e.firstName()+" "+e.lastName()).orElse(null);
        return new SettingsView(settings.approvalRequired(),settings.delegateEmployeeId(),name);
    }

    private Map<String,String> describe(UUID school,String name,boolean defaultPlan,List<UUID> classIds,List<UUID> studentIds,PaymentPlanTerms terms) {
        Map<String,String> lines=new LinkedHashMap<>();
        lines.put("Nom",name.strip());
        lines.putAll(PaymentChangeDescriber.terms(terms));
        lines.put("Classes",names(classIds,id->classes.findByIdAndEstablishmentId(id,school).orElseThrow(TuitionNotFoundException::new).name()));
        lines.put("Élèves nommés",names(studentIds,id->{
            var student=students.findByIdAndEstablishmentId(id,school).orElseThrow(TuitionNotFoundException::new);
            return student.firstName()+" "+student.lastName();
        }));
        lines.put("Modèle par défaut",PaymentChangeDescriber.yes(defaultPlan));
        return lines;
    }
    private static String names(List<UUID> ids,java.util.function.Function<UUID,String> name) {
        return ids.isEmpty()?"aucun choix particulier":ids.stream().map(name).sorted().collect(Collectors.joining(", "));
    }
    private static List<UUID> orEmpty(List<UUID> ids) { return ids==null?List.of():ids; }
    private static String title(String action,StudentFeeCharge charge) { return action+" — "+charge.studentFirstName()+" "+charge.studentLastName(); }
    private static String money(BigDecimal amount,String currency) { return DisplayMoney.format(amount,currency); }
}
