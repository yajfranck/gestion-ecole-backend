package com.galactique.gestionecole.subscriptions.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionRepository {
	void insert(Subscription subscription);

	Optional<Subscription> find(UUID subscriptionId);

	Optional<Subscription> findForUpdate(UUID subscriptionId);

	/** L'abonnement le plus récent est le seul qui pilote l'accès de l'école. */
	Optional<Subscription> findLatest(UUID establishmentId);

	/** Verrouille l'abonnement en vigueur ; rien n'est verrouillé pour une école sans abonnement. */
	Optional<Subscription> lockCurrent(UUID establishmentId);

	boolean hasEarlier(Subscription subscription);

	SubscriptionPage findPage(SubscriptionStatus status, int page, int size);

	List<UUID> findIdsToRefresh();

	/** Enregistre l'état, la suspension manuelle et la licence pilotée. */
	void updateState(Subscription subscription, Instant at);

	/** Une limite nulle est illimitée. */
	void updateQuotas(UUID subscriptionId, Integer maxActiveStudents, Integer maxStaff, Integer maxCampuses, Instant at);

	void insertInvoice(SaasInvoice invoice, String actor, Instant at);

	void cancelInvoice(UUID invoiceId, String reason, String actor, Instant at);

	/** Numéro suivant de l'année, réservé jusqu'à la fin de la transaction. */
	long nextInvoiceNumber(int year);

	List<SaasInvoice> findInvoices(UUID subscriptionId);

	Map<UUID, List<SaasInvoice>> findInvoices(Collection<UUID> subscriptionIds);

	Optional<UUID> findSubscriptionIdByInvoice(UUID invoiceId);

	Optional<UUID> findSubscriptionIdByPayment(UUID paymentId);

	/** La clé est unique pour toute la plateforme ; {@code DuplicateKeyException} si elle vient d'être utilisée ailleurs. */
	void insertPayment(SaasPayment payment, String idempotencyKey);

	Optional<SaasPayment> findPaymentByIdempotencyKey(String idempotencyKey);

	void insertReversal(UUID paymentId, String reason, String actor, Instant at);

	void insertEvent(SubscriptionEvent event);

	List<SubscriptionEvent> findEvents(UUID subscriptionId);

	/** Élèves ayant une inscription active dans une année non terminée, employés et campus actifs. */
	Map<UUID, SubscriptionUsage> findUsage(Collection<UUID> establishmentIds, LocalDate today);

	/** L'inscription ajoute-t-elle un élève au décompte ? Non si l'année est terminée ou l'élève déjà compté. */
	boolean addsActiveStudent(UUID establishmentId, UUID academicYearId, UUID studentId, LocalDate today);

	/** L'année compte-t-elle dans le quota d'élèves ? */
	boolean isYearCounted(UUID establishmentId, UUID academicYearId, LocalDate today);
}
