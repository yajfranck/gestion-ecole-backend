package com.galactique.gestionecole.onlinepayments.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.onlinepayments.application.OnlinePayment;
import com.galactique.gestionecole.onlinepayments.application.OnlinePaymentService;
import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.students.domain.StudentRepository;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Compte marchand de l'école et suivi des paiements en ligne. */
@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}")
public class OnlinePaymentController {
	public record KeyRequest(@NotBlank @Size(min = 8, max = 200) String publicKey) { }

	/** La clé n'est jamais renvoyée, seulement ses quatre derniers caractères. */
	public record SettingsResponse(boolean ready, boolean configured, String keyHint, boolean testMode, Instant configuredAt, int toReview) {
		static SettingsResponse from(OnlinePaymentService.Settings value) {
			var account = value.account();
			return new SettingsResponse(value.encryptionReady(), account != null, account == null ? null : account.keyHint(), account != null && account.testMode(),
				account == null ? null : account.createdAt(), value.toReview());
		}
	}

	public record StaffPaymentResponse(UUID id, UUID studentId, String studentName, String feeName, BigDecimal amount, String currency, String methodCode,
		OnlinePayment.Status status, String issue, String providerReference, UUID paymentId, Instant createdAt, Instant completedAt, String resolvedBy, String resolutionNote) { }

	public record ResolveRequest(@NotBlank @Size(max = 500) String note) { }

	private final OnlinePaymentService service;
	private final StudentRepository students;

	public OnlinePaymentController(OnlinePaymentService service, StudentRepository students) {
		this.service = service;
		this.students = students;
	}

	@GetMapping("/online-payment-settings")
	@PreAuthorize("hasAuthority('can_payment_method_update')")
	public SettingsResponse getOnlinePaymentSettings(@PathVariable UUID establishmentId, Authentication authentication) {
		return SettingsResponse.from(service.findSettings(establishmentId, authentication.getName()));
	}

	@PutMapping("/online-payment-settings")
	@PreAuthorize("hasAuthority('can_payment_method_update')")
	public SettingsResponse saveOnlinePaymentKey(@PathVariable UUID establishmentId, @Valid @RequestBody KeyRequest request, Authentication authentication) {
		return SettingsResponse.from(service.saveKey(establishmentId, request.publicKey(), authentication.getName()));
	}

	/** Ferme le paiement en ligne ; les paiements déjà ouverts restent vérifiés. */
	@DeleteMapping("/online-payment-settings")
	@PreAuthorize("hasAuthority('can_payment_method_update')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void removeOnlinePaymentKey(@PathVariable UUID establishmentId, Authentication authentication) {
		service.removeKey(establishmentId, authentication.getName());
	}

	/** Les 100 paiements les plus récents. */
	@GetMapping("/online-payments")
	@PreAuthorize("hasAuthority('can_tuition_read')")
	public List<StaffPaymentResponse> getOnlinePayments(@PathVariable UUID establishmentId, @RequestParam(required = false) OnlinePayment.Status status,
		Authentication authentication) {
		return describe(service.findForSchool(establishmentId, status, authentication.getName()));
	}

	@PostMapping("/online-payments/{onlinePaymentId}/retry")
	@PreAuthorize("hasAuthority('can_payment_record')")
	public StaffPaymentResponse retryOnlinePayment(@PathVariable UUID establishmentId, @PathVariable UUID onlinePaymentId, Authentication authentication) {
		return describe(List.of(service.retry(establishmentId, onlinePaymentId, authentication.getName()))).getFirst();
	}

	@PostMapping("/online-payments/{onlinePaymentId}/resolution")
	@PreAuthorize("hasAuthority('can_payment_record')")
	public StaffPaymentResponse resolveOnlinePayment(@PathVariable UUID establishmentId, @PathVariable UUID onlinePaymentId,
		@Valid @RequestBody ResolveRequest request, Authentication authentication) {
		return describe(List.of(service.resolve(establishmentId, onlinePaymentId, request.note(), authentication.getName()))).getFirst();
	}

	private List<StaffPaymentResponse> describe(List<OnlinePayment> payments) {
		Map<UUID, String> names = payments.stream().map(OnlinePayment::studentId).distinct().flatMap(id -> students.findIncludingArchivedByIdAndEstablishmentId(id, payments.getFirst().establishmentId()).stream())
			.collect(Collectors.toMap(Student::id, student -> student.lastName() + " " + student.firstName()));
		return payments.stream().map(value -> new StaffPaymentResponse(value.id(), value.studentId(), names.get(value.studentId()), value.feeName(), value.amount(),
			value.currency(), value.methodCode(), value.status(), value.issue(), value.providerReference(), value.paymentId(), value.createdAt(), value.completedAt(),
			value.resolvedBy(), value.resolutionNote())).toList();
	}
}
