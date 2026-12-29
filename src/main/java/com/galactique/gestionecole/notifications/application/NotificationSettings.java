package com.galactique.gestionecole.notifications.application;

import com.galactique.gestionecole.notifications.application.GuardianNotice.Kind;

public record NotificationSettings(boolean smsAbsence, boolean smsPaymentReminder, boolean smsReportCard, int monthlySmsLimit) {
	static final NotificationSettings DEFAULT = new NotificationSettings(false, false, false, 500);

	boolean sms(Kind kind) {
		return switch (kind) {
			case ABSENCE -> smsAbsence;
			case PAYMENT_REMINDER -> smsPaymentReminder;
			case REPORT_CARD -> smsReportCard;
			// Action explicite de l'école : l'accès par téléphone n'a de sens qu'annoncé.
			case PHONE_ACCESS -> true;
		};
	}
}
