package com.galactique.gestionecole.tuition.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface PaymentScheduleRepository {
    record Plan(UUID id, UUID establishmentId, UUID feeTypeId, UUID feeId, UUID academicYearId,
        List<UUID> schoolClassIds, List<UUID> studentIds, String enrollmentType, String name, int version, UUID replacesPlanId,
        boolean defaultPlan, boolean enabled, PaymentPlanTerms terms, Instant createdAt, String createdBy) {
        public Plan {
            schoolClassIds = List.copyOf(schoolClassIds);
            studentIds = List.copyOf(studentIds);
        }
        /** Compatibilité : renseigné seulement pour un modèle visant exactement une classe. */
        public UUID schoolClassId() { return schoolClassIds.size() == 1 ? schoolClassIds.getFirst() : null; }
        /** Une classe ou un élève ciblé suffit ; sans cible, le modèle vaut pour tous. */
        public boolean targets(UUID schoolClass, UUID student) {
            return schoolClassIds.isEmpty() && studentIds.isEmpty()
                || schoolClass != null && schoolClassIds.contains(schoolClass)
                || student != null && studentIds.contains(student);
        }
    }
    record Schedule(UUID chargeId, UUID establishmentId, UUID studentId, UUID academicYearId, UUID enrollmentId,
        UUID planId, boolean legacy, BigDecimal grossAmount, BigDecimal discountAmount,
        BigDecimal minimumAtEnrollment, PaymentPlanTerms terms, String lifecycle, Instant createdAt, String createdBy) { }
    record Installment(UUID id, UUID chargeId, UUID establishmentId, UUID studentId, int order, String label,
        BigDecimal originalAmount, BigDecimal amount, BigDecimal paid, LocalDate dueOn, LocalDate graceEndsOn,
        boolean requiredAtEnrollment, boolean deposit, PaymentPlanTerms.DateRule dateRule,
        String lifecycle, boolean deferred, Instant settledAt, Instant createdAt, String currency, String feeName, String studentName) {
        public Installment(UUID id,UUID chargeId,UUID establishmentId,UUID studentId,int order,String label,
            BigDecimal originalAmount,BigDecimal amount,BigDecimal paid,LocalDate dueOn,LocalDate graceEndsOn,
            boolean requiredAtEnrollment,boolean deposit,PaymentPlanTerms.DateRule dateRule,String lifecycle,
            boolean deferred,Instant settledAt,Instant createdAt) {
            this(id,chargeId,establishmentId,studentId,order,label,originalAmount,amount,paid,dueOn,graceEndsOn,
                requiredAtEnrollment,deposit,dateRule,lifecycle,deferred,settledAt,createdAt,null,null,null);
        }
        public BigDecimal balance() { return amount.subtract(paid); }
        public boolean overdue(LocalDate date) { return lifecycle.equals("ACTIVE") && balance().signum() > 0
            && graceEndsOn != null && date.isAfter(graceEndsOn); }
        public String status() {
            if (lifecycle.equals("CANCELLED") || lifecycle.equals("RESCHEDULED")) { return "CANCELLED"; }
            if (lifecycle.equals("WAIVED")) { return "WAIVED"; }
            return balance().signum() == 0 ? "PAID" : paid.signum() > 0 ? "PARTIALLY_PAID" : "PENDING";
        }
    }
    record Allocation(UUID id, UUID paymentId, UUID installmentId, UUID chargeId, UUID establishmentId,
        UUID studentId, BigDecimal amount, BigDecimal reversed, Instant createdAt) { }
    record Event(UUID id, UUID chargeId, String kind, String reason, String beforeJson, String afterJson,
        String createdBy, Instant createdAt) { }
    record Operation(UUID studentId, String requestHash, String responseJson) { }
    record Reversal(UUID id, UUID paymentId, UUID chargeId, UUID establishmentId, UUID studentId,
        BigDecimal amount, String kind, String reason, String createdBy, Instant createdAt) { }
    record Credit(UUID id, UUID establishmentId, UUID studentId, String currency, BigDecimal amount,
        String kind, String receiptNumber, String reason, String createdBy, Instant createdAt) { }
    record ReminderSettings(UUID establishmentId, boolean enabled, int daysBefore, int repeatDays, String zoneId) { }
    record Notification(UUID id, UUID installmentId, UUID establishmentId, UUID studentId,
        String studentName, String kind, LocalDate notificationDate, String message, Instant createdAt) { }
    record Filter(UUID studentId, UUID schoolClassId, UUID feeTypeId, LocalDate from, LocalDate to,
        String status, boolean overdueOnly, LocalDate asOf, int page, int size) { }
    void lockStudent(UUID school, UUID student);
    List<Plan> plans(UUID school);
    Optional<Plan> plan(UUID school, UUID plan);
    void savePlan(Plan plan);
    void disablePlan(UUID school, UUID plan);
    Optional<Schedule> schedule(UUID school, UUID student, UUID charge);
    void saveSchedule(Schedule schedule);
    /** Écritures en lot JDBC, pour les échéanciers créés ensemble. */
    void saveSchedules(List<Schedule> schedules);
    void saveInstallments(List<Installment> installments);
    record StudentEvent(UUID studentId, Event event) { }
    void events(UUID school, List<StudentEvent> events);
    void updateSchedule(UUID charge, BigDecimal discount, BigDecimal minimum, String lifecycle);
    List<Installment> installments(UUID school, UUID student, UUID charge);
    List<Installment> installments(UUID school, UUID year, Filter filter);
    /** Lectures en lot, par créance ; une créance sans versement, échéancier ou retard est absente du résultat. */
    Map<UUID, BigDecimal> paidByCharge(UUID school, Collection<UUID> charges);
    Map<UUID, String> lifecycleByCharge(UUID school, Collection<UUID> charges);
    Map<UUID, List<Installment>> installmentsByCharge(UUID school, Collection<UUID> charges);
    /** Retard et prochaine échéance des créances ayant encore une échéance à régler. */
    Map<UUID, DueState> dueStates(UUID school, Collection<UUID> charges, LocalDate today);
    record DueState(BigDecimal overdueBalance, LocalDate nextDueDate) { }
    /** Montant annulé ou remboursé, par versement concerné. */
    Map<UUID, BigDecimal> reversedByPayment(UUID school, Collection<UUID> charges);
    /** Créances fermées par l'annulation d'une inscription, à rouvrir en cas de réinscription. */
    Set<UUID> closedByEnrollmentCancellation(UUID school, Collection<UUID> charges);
    /** Rattache un échéancier fermé à une nouvelle inscription, avec ses nouvelles conditions. */
    void reopenSchedule(Schedule schedule);
    Map<UUID, com.galactique.gestionecole.enrollments.application.EnrollmentPaymentStatus> paymentStatuses(UUID school, UUID year);
    void saveInstallment(Installment installment);
    void updateInstallment(UUID id, BigDecimal amount, LocalDate due, LocalDate grace,
        String lifecycle, boolean deferred, Instant settledAt);
    void allocate(Allocation allocation);
    List<Allocation> allocations(UUID school, UUID payment);
    void saveReversal(Reversal reversal);
    void reverseAllocation(UUID reversal, UUID allocation, BigDecimal amount);
    List<Reversal> reversals(UUID school, UUID student);
    void event(UUID school, UUID student, Event event);
    List<Event> events(UUID school, UUID student, UUID charge);
    Optional<Operation> operation(UUID school, String key);
    void operation(UUID id, UUID school, UUID student, String key, String hash, String json, String kind, Instant at);
    List<Credit> credits(UUID school, UUID student);
    void credit(Credit credit);
    void creditPaymentMethod(UUID creditId, String paymentMethodCode);
    /** Une inscription annulée la même année ne fait pas de l'élève un ancien. */
    boolean renewal(UUID school, UUID student, UUID currentEnrollment, UUID year);
    /** Parmi ces élèves inscrits pour l'année, ceux que {@link #renewal} considère comme anciens. */
    Set<UUID> renewedStudents(UUID school, UUID year, Collection<UUID> students);
    ReminderSettings reminderSettings(UUID school);
    /** Écoles actives dont les rappels ne sont pas coupés ; ils sont actifs tant que l'école n'a rien réglé. */
    List<UUID> schoolsToRemind();
    void saveReminderSettings(ReminderSettings settings, String actor, Instant at);
    void notification(Notification notification);
    List<Notification> notifications(UUID school, int page, int size);
    /** Écoles ouvertes des enfants actuellement liés au compte. */
    List<UUID> guardianSchools(String username);
    /** {@code student} null : tous les enfants liés au compte. */
    List<Notification> guardianNotifications(String username, Collection<UUID> schools, UUID student, int page, int size);
}
