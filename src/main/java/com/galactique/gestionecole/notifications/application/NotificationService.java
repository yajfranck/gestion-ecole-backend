package com.galactique.gestionecole.notifications.application;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.shared.PhoneNumbers;
import com.galactique.gestionecole.shared.sms.SmsGateway;

/** Prépare les messages des tuteurs dans la transaction de l'événement : un événement annulé n'est jamais annoncé. */
@Service
public class NotificationService {
	private static final int MAX_BODY = 500;

	public record Overview(NotificationSettings settings, boolean smsAvailable, int smsUsed, int smsFailed) { }

	private final NotificationRepository notifications;
	private final SmsGateway sms;
	private final CallerScopeService callerScope;
	private final Clock clock;

	public NotificationService(NotificationRepository notifications, SmsGateway sms, CallerScopeService callerScope, Clock clock) {
		this.notifications = notifications;
		this.sms = sms;
		this.callerScope = callerScope;
		this.clock = clock;
	}

	@EventListener
	@Transactional
	public void announce(GuardianNotice notice) {
		Instant now = clock.instant();
		var settings = notifications.findSettings(notice.establishmentId()).orElse(NotificationSettings.DEFAULT);
		int remaining = sms.available() && settings.sms(notice.kind())
			? settings.monthlySmsLimit() - notifications.usage(notice.establishmentId(), startOfMonth(now)).used() : 0;
		if (remaining <= 0) {
			return;
		}
		String body = notice.text().replace("{eleve}", notifications.findFirstName(notice.studentId()).orElse("votre enfant"));
		body = body.length() > MAX_BODY ? body.substring(0, MAX_BODY) : body;
		for (var recipient : notifications.findRecipients(notice.studentId())) {
			if (notice.onlyGuardianId() != null && !notice.onlyGuardianId().equals(recipient.guardianId())) {
				continue;
			}
			if (remaining > 0 && PhoneNumbers.mobile(recipient.phone()).isPresent()) {
				notifications.enqueue(recipient.guardianId(), notice, body, now);
				remaining--;
			}
		}
	}

	@Transactional(readOnly = true)
	public Overview find(UUID establishmentId, String username) {
		callerScope.requireEstablishment(username, establishmentId);
		var usage = notifications.usage(establishmentId, startOfMonth(clock.instant()));
		return new Overview(notifications.findSettings(establishmentId).orElse(NotificationSettings.DEFAULT), sms.available(), usage.used(), usage.failed());
	}

	@Transactional
	public Overview save(UUID establishmentId, NotificationSettings settings, String username) {
		callerScope.requireEstablishment(username, establishmentId);
		notifications.saveSettings(establishmentId, settings, username, clock.instant());
		return find(establishmentId, username);
	}

	private static Instant startOfMonth(Instant now) { return YearMonth.from(now.atOffset(ZoneOffset.UTC)).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC); }
}
