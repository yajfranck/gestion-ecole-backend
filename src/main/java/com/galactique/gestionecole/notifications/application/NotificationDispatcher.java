package com.galactique.gestionecole.notifications.application;

import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.galactique.gestionecole.notifications.application.NotificationRepository.Message;
import com.galactique.gestionecole.shared.PhoneNumbers;
import com.galactique.gestionecole.shared.sms.SmsGateway;

/** Vide la file hors transaction. Un message est réservé avant l'envoi : deux instances ne l'envoient pas ensemble. */
@Component
public class NotificationDispatcher {
	private static final Logger logger = LoggerFactory.getLogger(NotificationDispatcher.class);
	private static final int BATCH = 100;
	private static final int MAX_ATTEMPTS = 5;
	/** Une absence annoncée le surlendemain n'est plus utile. */
	private static final Duration LIFETIME = Duration.ofHours(24);

	private final NotificationRepository notifications;
	private final SmsGateway sms;
	private final Clock clock;

	public NotificationDispatcher(NotificationRepository notifications, SmsGateway sms, Clock clock) {
		this.notifications = notifications;
		this.sms = sms;
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "${app.notifications.interval:PT15S}", initialDelayString = "${app.notifications.interval:PT15S}")
	public void dispatch() {
		for (var message : notifications.findDue(clock.instant(), BATCH)) {
			var now = clock.instant();
			if (!notifications.claim(message, now.plus(Duration.ofMinutes(2L << message.attempts())))) {
				continue;
			}
			if (message.createdAt().plus(LIFETIME).isBefore(now)) {
				notifications.close(message.id(), "EXPIRED", now);
				continue;
			}
			try {
				notifications.close(message.id(), deliver(message) ? "SENT" : "FAILED", clock.instant());
			} catch (RuntimeException exception) {
				// Ni numéro ni texte dans les journaux.
				logger.warn("Notification {} not sent, attempt {}, cause={}", message.id(), message.attempts() + 1, exception.getClass().getSimpleName());
				if (message.attempts() + 1 >= MAX_ATTEMPTS) {
					notifications.close(message.id(), "FAILED", clock.instant());
				}
			}
		}
	}

	private boolean deliver(Message message) {
		var phone = PhoneNumbers.mobile(message.phone());
		phone.ifPresent(value -> sms.send(value, message.body()));
		return phone.isPresent();
	}
}
