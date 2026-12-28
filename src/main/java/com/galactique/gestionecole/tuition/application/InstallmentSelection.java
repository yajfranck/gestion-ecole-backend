package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;


/**
 * Répartition d'un versement sur les tranches désignées par la caisse. {@code skipped} liste les tranches antérieures
 * laissées impayées : leur présence exige une dérogation.
 */
record InstallmentSelection(List<Share> shares,List<Line> skipped,BigDecimal expectedAmount) {
    record Line(UUID id,int order,String label,BigDecimal balance,LocalDate dueOn) { }
    record Share(Line line,BigDecimal amount) { }
    boolean outOfOrder() { return !skipped.isEmpty(); }

    static InstallmentSelection of(List<Line> lines,List<Integer> orders,BigDecimal amount) {
        var open=lines.stream().filter(line->line.balance().signum()>0)
            .sorted(Comparator.comparing(Line::dueOn,Comparator.nullsLast(Comparator.naturalOrder())).thenComparingInt(Line::order)).toList();
        Set<Line> chosen=new HashSet<>();
        for(Integer order:orders) {
            if(!chosen.add(find(open,order))) { throw new TuitionValidationException("installmentOrders must be unique"); }
        }
        List<Share> shares=new ArrayList<>();
        List<Line> pending=new ArrayList<>(),skipped=List.of();
        BigDecimal remaining=amount;
        for(var line:open) {
            if(!chosen.contains(line)) { pending.add(line);continue; }
            BigDecimal part=remaining.min(line.balance());
            if(part.signum()<=0) { break; }
            shares.add(new Share(line,part));remaining=remaining.subtract(part);
            skipped=List.copyOf(pending);
        }
        // Le versement ne déborde pas sur une tranche que la caisse n'a pas désignée.
        if(remaining.signum()>0) { throw new TuitionConflictException(); }
        return new InstallmentSelection(List.copyOf(shares),skipped,shares.getFirst().line().balance());
    }
    /** Un modèle appliqué à l'encaissement décale les rangs affichés d'un multiple de {@code REOPENED_ORDER_STEP}. */
    private static Line find(List<Line> open,int order) {
        return open.stream().filter(line->line.order()==order).findFirst()
            .or(()->open.stream().filter(line->line.order()%PaymentScheduleManager.REOPENED_ORDER_STEP==order).findFirst())
            .orElseThrow(TuitionConflictException::new);
    }
    /** Tranches après une remise, qui réduit d'abord les plus lointaines. */
    static List<Line> afterDiscount(List<Line> lines,BigDecimal discount) {
        List<Line> result=new ArrayList<>();
        BigDecimal remaining=discount;
        for(var line:lines.stream().sorted(Comparator.comparing(Line::dueOn,Comparator.nullsLast(Comparator.naturalOrder())).thenComparingInt(Line::order).reversed()).toList()) {
            BigDecimal part=remaining.min(line.balance());
            remaining=remaining.subtract(part);
            result.add(new Line(line.id(),line.order(),line.label(),line.balance().subtract(part),line.dueOn()));
        }
        return result;
    }
}
