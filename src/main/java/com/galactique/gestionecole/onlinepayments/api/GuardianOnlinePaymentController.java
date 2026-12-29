package com.galactique.gestionecole.onlinepayments.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.guardians.application.GuardianChildPortalApplicationService;
import com.galactique.gestionecole.guardians.application.GuardianNotFoundException;
import com.galactique.gestionecole.onlinepayments.application.OnlinePayment;
import com.galactique.gestionecole.onlinepayments.application.OnlinePaymentService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Paiement mobile des frais de son propre enfant. */
@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/guardians/me/children/{studentId}/school-years/{academicYearId}")
public class GuardianOnlinePaymentController {
	public record StartRequest(@NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal amount, @NotBlank @Size(max = 40) String methodCode,
		@NotBlank @Size(max = 40) String phone) { }

	public record PaymentResponse(UUID id, UUID chargeId, String feeName, BigDecimal amount, String currency, String methodCode, OnlinePayment.Status status,
		String authorizationUrl, UUID paymentId, Instant createdAt) {
		static PaymentResponse from(OnlinePayment value) {
			return value == null ? null : new PaymentResponse(value.id(), value.chargeId(), value.feeName(), value.amount(), value.currency(), value.methodCode(),
				value.status(), value.authorizationUrl(), value.paymentId(), value.createdAt());
		}
	}

	public record OptionsResponse(boolean available, List<OnlinePaymentService.Method> methods, BigDecimal balance, BigDecimal expectedAmount, String currency,
		boolean partialAllowed, PaymentResponse pending) { }

	private final OnlinePaymentService service;
	private final GuardianChildPortalApplicationService portal;

	public GuardianOnlinePaymentController(OnlinePaymentService service, GuardianChildPortalApplicationService portal) {
		this.service = service;
		this.portal = portal;
	}

	@GetMapping("/tuition-fees/{chargeId}/online-payment-options")
	@PreAuthorize("hasAuthority('can_guardian_payment_write')")
	public OptionsResponse getChildOnlinePaymentOptions(@PathVariable UUID establishmentId, @PathVariable UUID studentId, @PathVariable UUID academicYearId,
		@PathVariable UUID chargeId, Authentication authentication) {
		portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId);
		var value = service.findOptions(establishmentId, academicYearId, studentId, chargeId);
		return new OptionsResponse(value.available(), value.methods(), value.balance(), value.expectedAmount(), value.currency(), value.partialAllowed(),
			PaymentResponse.from(value.pending()));
	}

	@PostMapping("/tuition-fees/{chargeId}/online-payments")
	@PreAuthorize("hasAuthority('can_guardian_payment_write')")
	@ResponseStatus(HttpStatus.CREATED)
	public PaymentResponse startChildOnlinePayment(@PathVariable UUID establishmentId, @PathVariable UUID studentId, @PathVariable UUID academicYearId,
		@PathVariable UUID chargeId, @Valid @RequestBody StartRequest request, Authentication authentication) {
		portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId);
		return PaymentResponse.from(service.start(establishmentId, academicYearId, studentId, chargeId, request.amount(), request.methodCode(), request.phone(),
			authentication.getName()));
	}

	@GetMapping("/online-payments")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public List<PaymentResponse> getChildOnlinePayments(@PathVariable UUID establishmentId, @PathVariable UUID studentId, @PathVariable UUID academicYearId,
		Authentication authentication) {
		portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId);
		return service.findForStudent(establishmentId, academicYearId, studentId).stream().map(PaymentResponse::from).toList();
	}

	@GetMapping("/online-payments/{onlinePaymentId}")
	@PreAuthorize("hasAuthority('can_guardian_read_children')")
	public PaymentResponse getChildOnlinePayment(@PathVariable UUID establishmentId, @PathVariable UUID studentId, @PathVariable UUID academicYearId,
		@PathVariable UUID onlinePaymentId, Authentication authentication) {
		portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId);
		return service.refresh(establishmentId, studentId, onlinePaymentId).map(PaymentResponse::from).orElseThrow(GuardianNotFoundException::new);
	}

	/** Renvoie l'état après la demande : le paiement a pu aboutir entre-temps. */
	@DeleteMapping("/online-payments/{onlinePaymentId}")
	@PreAuthorize("hasAuthority('can_guardian_payment_write')")
	public PaymentResponse cancelChildOnlinePayment(@PathVariable UUID establishmentId, @PathVariable UUID studentId, @PathVariable UUID academicYearId,
		@PathVariable UUID onlinePaymentId, Authentication authentication) {
		portal.requireEnrollment(authentication.getName(), establishmentId, studentId, academicYearId);
		return service.cancel(establishmentId, studentId, onlinePaymentId).map(PaymentResponse::from).orElseThrow(GuardianNotFoundException::new);
	}
}
