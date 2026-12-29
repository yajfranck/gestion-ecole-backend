package com.galactique.gestionecole.notifications.api;

import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.notifications.application.NotificationService;
import com.galactique.gestionecole.notifications.application.NotificationSettings;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

@RestController
@RequestMapping("/api/v1")
public class NotificationController {
	public record SettingsRequest(@NotNull Boolean smsAbsence, @NotNull Boolean smsPaymentReminder, @NotNull Boolean smsReportCard,
		@NotNull @Min(0) @Max(100000) Integer monthlySmsLimit) { }

	public record SettingsResponse(boolean smsAbsence, boolean smsPaymentReminder, boolean smsReportCard, int monthlySmsLimit, boolean smsAvailable,
		int smsUsedThisMonth, int smsFailedThisMonth) {
		static SettingsResponse from(NotificationService.Overview value) {
			var settings = value.settings();
			return new SettingsResponse(settings.smsAbsence(), settings.smsPaymentReminder(), settings.smsReportCard(), settings.monthlySmsLimit(),
				value.smsAvailable(), value.smsUsed(), value.smsFailed());
		}
	}

	private final NotificationService notifications;

	public NotificationController(NotificationService notifications) { this.notifications = notifications; }

	@GetMapping("/establishments/{establishmentId}/notification-settings")
	@PreAuthorize("hasAuthority('can_establishment_read')")
	public SettingsResponse getNotificationSettings(@PathVariable UUID establishmentId, Authentication authentication) {
		return SettingsResponse.from(notifications.find(establishmentId, authentication.getName()));
	}

	@PutMapping("/establishments/{establishmentId}/notification-settings")
	@PreAuthorize("hasAuthority('can_establishment_update')")
	public SettingsResponse saveNotificationSettings(@PathVariable UUID establishmentId, @Valid @RequestBody SettingsRequest request,
		Authentication authentication) {
		return SettingsResponse.from(notifications.save(establishmentId, new NotificationSettings(request.smsAbsence(), request.smsPaymentReminder(),
			request.smsReportCard(), request.monthlySmsLimit()), authentication.getName()));
	}
}
