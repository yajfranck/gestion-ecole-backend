package com.galactique.gestionecole.subscriptions.application;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToLongFunction;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.subscriptions.application.SubscriptionQuotaExceededException.Resource;
import com.galactique.gestionecole.subscriptions.domain.Subscription;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionRepository;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionUsage;

/**
 * Quotas de l'abonnement en vigueur. Une limite absente est illimitée et une école sans abonnement n'est ni limitée
 * ni verrouillée. L'abonnement reste verrouillé jusqu'à la fin de la transaction appelante : deux ajouts concurrents
 * ne peuvent pas dépasser ensemble la limite. À appeler avant d'écrire la ressource comptée.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class SubscriptionQuotaService {
	private final SubscriptionRepository subscriptions;
	private final SubscriptionCalendar calendar;

	public SubscriptionQuotaService(SubscriptionRepository subscriptions, SubscriptionCalendar calendar) {
		this.subscriptions = subscriptions;
		this.calendar = calendar;
	}

	public void requireStudentCapacity(UUID establishmentId, int additional) {
		require(establishmentId, additional, Resource.ACTIVE_STUDENTS, Subscription::maxActiveStudents,
			SubscriptionUsage::activeStudents);
	}

	/** Un élève déjà inscrit dans une autre année non terminée n'est compté qu'une fois. */
	public void requireEnrollmentCapacity(UUID establishmentId, UUID academicYearId, UUID studentId) {
		if (subscriptions.lockCurrent(establishmentId).filter(item -> item.maxActiveStudents() != null).isPresent()
			&& subscriptions.addsActiveStudent(establishmentId, academicYearId, studentId, calendar.today())) {
			requireStudentCapacity(establishmentId, 1);
		}
	}

	/** Lot d'élèves nouveaux ; une année terminée ne compte pas. */
	public void requireEnrollmentCapacity(UUID establishmentId, UUID academicYearId, int newStudents) {
		if (subscriptions.isYearCounted(establishmentId, academicYearId, calendar.today())) {
			requireStudentCapacity(establishmentId, newStudents);
		}
	}

	/** {@code additional} vaut 0 pour un employé déjà compté, par exemple à l'acceptation de son invitation. */
	public void requireStaffCapacity(UUID establishmentId, int additional) {
		require(establishmentId, additional, Resource.STAFF, Subscription::maxStaff, SubscriptionUsage::staff);
	}

	public void requireCampusCapacity(UUID establishmentId, int additional) {
		require(establishmentId, additional, Resource.CAMPUSES, Subscription::maxCampuses, SubscriptionUsage::campuses);
	}

	private void require(UUID establishmentId, int additional, Resource resource, Function<Subscription, Integer> limit,
		ToLongFunction<SubscriptionUsage> used) {
		subscriptions.lockCurrent(establishmentId).map(limit).ifPresent(maximum -> {
			long current = used.applyAsLong(subscriptions.findUsage(List.of(establishmentId), calendar.today())
				.getOrDefault(establishmentId, SubscriptionUsage.NONE));
			if (current + additional > maximum) {
				throw new SubscriptionQuotaExceededException(resource, maximum, current);
			}
		});
	}
}
