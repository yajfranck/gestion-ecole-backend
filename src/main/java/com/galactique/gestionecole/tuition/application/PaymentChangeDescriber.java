package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

import com.galactique.gestionecole.tuition.domain.PaymentChange.Detail;
import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms;
import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms.*;

/** Résumé français d'un modèle de paiement : le valideur doit voir chaque règle modifiée. */
final class PaymentChangeDescriber {
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private PaymentChangeDescriber() { }
    static String date(LocalDate date) { return date==null?"sans date":DATE.format(date); }

    static List<Detail> changes(Map<String,String> before,Map<String,String> after) {
        List<Detail> result=new ArrayList<>();
        after.forEach((label,value)->{ if(!Objects.equals(before.get(label),value)) { result.add(new Detail(label,before.get(label),value)); } });
        return result;
    }
    static Map<String,String> terms(PaymentPlanTerms t) {
        Map<String,String> lines=new LinkedHashMap<>();
        lines.put("Règlement",switch(t.mode()) { case FULL->"en une fois";case INSTALLMENTS->"par tranches";case DEFERRED->"différé";case PERIODIC->"périodique"; }
            +(t.chargeMode()==ChargeMode.RECURRING?", montant à chaque période":""));
        lines.put("Tranches",t.installments().isEmpty()?"aucune":t.installments().stream().map(PaymentChangeDescriber::item).collect(Collectors.joining(" ; ")));
        lines.put("Versement partiel",switch(t.partialPaymentPolicy()) { case ALLOWED->"accepté";case DEROGATION_REQUIRED->"sur dérogation";case REFUSED->"refusé"; });
        var offer=t.discountOffer();
        lines.put("Remise",offer==null?"aucune":offer.label()+" : "+value(offer.value())+(offer.validUntil()==null?"":", jusqu’au "+date(offer.validUntil()))
            +(offer.derogationRequired()?", sur dérogation":""));
        lines.put("Acompte",t.deposit()==null?"aucun":value(t.deposit())+(t.depositDate()==null?"":", "+due(t.depositDate()))+(t.depositRequired()?", obligatoire":""));
        lines.put("Minimum à l’inscription",t.minimumAtEnrollment()==null?"aucun":value(t.minimumAtEnrollment()));
        lines.put("Report maximal",t.maximumDeferred()==null?"sans limite":number(t.maximumDeferred()));
        lines.put("Report soumis à accord",yes(t.deferralApprovalRequired()));
        lines.put("Solde exigé avant confirmation",yes(t.fullPaymentBeforeConfirmation()));
        lines.put("Délai de grâce",t.graceDays()+" jours");
        lines.put("Périodicité",t.periodicity()==null?"aucune":switch(t.periodicity()) { case WEEKLY->"hebdomadaire";case MONTHLY->"mensuelle";case QUARTERLY->"trimestrielle";
            case SEMIANNUAL->"semestrielle";case CUSTOM->"personnalisée"; }+", du "+date(t.startsOn())+" au "+date(t.endsOn())
            +(t.installmentCount()==null?"":", "+t.installmentCount()+" échéances")+(t.paymentDay()==null?"":", le "+t.paymentDay()));
        return lines;
    }
    static String yes(boolean value) { return value?"oui":"non"; }
    private static String item(Item i) {
        return i.label()+(i.value()==null?"":" "+value(i.value()))+(i.due()==null?"":", "+due(i.due()))
            +(i.requiredAtEnrollment()?", exigée à l’inscription":"")+(i.graceDays()>0?", grâce "+i.graceDays()+" jours":"");
    }
    private static String value(Value v) {
        return (v.percentage()!=null?number(v.percentage())+" %":v.amount()==null?"":number(v.amount()))+(v.basis()==Basis.BALANCE_AFTER_DEPOSIT?" du solde après acompte":"");
    }
    private static String number(BigDecimal value) { return value.signum()==0?"0":value.stripTrailingZeros().toPlainString().replace('.',','); }
    private static String due(DateRule rule) {
        if(rule.anchor()==Anchor.FIXED) { return "le "+date(rule.date()); }
        if(rule.anchor()==null) { return "sans date"; }
        int days=rule.offsetDays()==null?0:rule.offsetDays();
        String anchor=switch(rule.anchor()) { case ENROLLMENT->"l’inscription";case SCHOOL_START->"la rentrée";case CONFIRMATION->"la confirmation";
            case FIRST_INSTALLMENT->"la première tranche";case PREVIOUS_INSTALLMENT->"la tranche précédente";case DEPOSIT_PAYMENT->"le paiement de l’acompte";case FIXED->""; };
        return days==0?"à "+anchor.replace("le paiement","la date de paiement"):Math.abs(days)+" jours "+(days>0?"après ":"avant ")+anchor;
    }
}
