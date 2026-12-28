package com.galactique.gestionecole.subscriptions.api.controller;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.shared.api.dto.PageResponse;
import com.galactique.gestionecole.subscriptions.api.dto.CreateSubscriptionRequest;
import com.galactique.gestionecole.subscriptions.api.dto.RecordSaasPaymentRequest;
import com.galactique.gestionecole.subscriptions.api.dto.SaasInvoiceResponse;
import com.galactique.gestionecole.subscriptions.api.dto.SubscriptionEventResponse;
import com.galactique.gestionecole.subscriptions.api.dto.SubscriptionReasonRequest;
import com.galactique.gestionecole.subscriptions.api.dto.UpdateSubscriptionQuotasRequest;
import com.galactique.gestionecole.subscriptions.api.dto.SubscriptionResponse;
import com.galactique.gestionecole.subscriptions.application.SubscriptionApplicationService;
import com.galactique.gestionecole.subscriptions.domain.SubscriptionStatus;

@RestController
@RequestMapping("/api/v1/admin")
public class SubscriptionAdminController {
	private final SubscriptionApplicationService subscriptions;

	public SubscriptionAdminController(SubscriptionApplicationService subscriptions) {
		this.subscriptions = subscriptions;
	}

	@GetMapping("/subscriptions")
	@PreAuthorize("hasAuthority('can_subscription_read_all')")
	public PageResponse<SubscriptionResponse> list(@RequestParam(required = false) SubscriptionStatus status,
		@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size, Authentication authentication) {
		var result = subscriptions.findAll(status, page, size, authentication.getName());
		return PageResponse.of(result.content().stream().map(SubscriptionResponse::from).toList(), result.page(),
			result.size(), result.totalElements());
	}

	@PostMapping("/establishments/{establishmentId}/subscriptions")
	@PreAuthorize("hasAuthority('can_subscription_create')")
	@ResponseStatus(HttpStatus.CREATED)
	public SubscriptionResponse create(@PathVariable UUID establishmentId,
		@Valid @RequestBody CreateSubscriptionRequest request, Authentication authentication) {
		return SubscriptionResponse.from(subscriptions.create(establishmentId, request.toCommand(), authentication.getName()));
	}

	@PostMapping("/subscriptions/{subscriptionId}/suspend")
	@PreAuthorize("hasAuthority('can_subscription_update')")
	public SubscriptionResponse suspend(@PathVariable UUID subscriptionId,
		@Valid @RequestBody SubscriptionReasonRequest request, Authentication authentication) {
		return SubscriptionResponse.from(subscriptions.suspend(subscriptionId, request.reason(), authentication.getName()));
	}

	@PostMapping("/subscriptions/{subscriptionId}/reactivate")
	@PreAuthorize("hasAuthority('can_subscription_update')")
	public SubscriptionResponse reactivate(@PathVariable UUID subscriptionId,
		@Valid @RequestBody SubscriptionReasonRequest request, Authentication authentication) {
		return SubscriptionResponse.from(subscriptions.reactivate(subscriptionId, request.reason(), authentication.getName()));
	}

	@PostMapping("/subscriptions/{subscriptionId}/cancel")
	@PreAuthorize("hasAuthority('can_subscription_update')")
	public SubscriptionResponse cancel(@PathVariable UUID subscriptionId,
		@Valid @RequestBody SubscriptionReasonRequest request, Authentication authentication) {
		return SubscriptionResponse.from(subscriptions.cancel(subscriptionId, request.reason(), authentication.getName()));
	}

	@PutMapping("/subscriptions/{subscriptionId}/quotas")
	@PreAuthorize("hasAuthority('can_subscription_update')")
	public SubscriptionResponse updateQuotas(@PathVariable UUID subscriptionId,
		@Valid @RequestBody UpdateSubscriptionQuotasRequest request, Authentication authentication) {
		return SubscriptionResponse.from(subscriptions.updateQuotas(subscriptionId, request.maxActiveStudents(),
			request.maxStaff(), request.maxCampuses(), authentication.getName()));
	}

	@GetMapping("/subscriptions/{subscriptionId}/invoices")
	@PreAuthorize("hasAuthority('can_subscription_read_all')")
	public List<SaasInvoiceResponse> invoices(@PathVariable UUID subscriptionId, Authentication authentication) {
		return subscriptions.findInvoices(subscriptionId, authentication.getName()).stream()
			.map(SaasInvoiceResponse::from).toList();
	}

	@GetMapping("/subscriptions/{subscriptionId}/events")
	@PreAuthorize("hasAuthority('can_subscription_read_all')")
	public List<SubscriptionEventResponse> events(@PathVariable UUID subscriptionId, Authentication authentication) {
		return subscriptions.findEvents(subscriptionId, authentication.getName()).stream()
			.map(SubscriptionEventResponse::from).toList();
	}

	@PostMapping("/subscriptions/{subscriptionId}/invoices")
	@PreAuthorize("hasAuthority('can_saas_invoice_create')")
	@ResponseStatus(HttpStatus.CREATED)
	public SaasInvoiceResponse issueInvoice(@PathVariable UUID subscriptionId, Authentication authentication) {
		return SaasInvoiceResponse.from(subscriptions.issueNextInvoice(subscriptionId, authentication.getName()));
	}

	@PostMapping("/invoices/{invoiceId}/cancel")
	@PreAuthorize("hasAuthority('can_saas_invoice_create')")
	public SaasInvoiceResponse cancelInvoice(@PathVariable UUID invoiceId,
		@Valid @RequestBody SubscriptionReasonRequest request, Authentication authentication) {
		return SaasInvoiceResponse.from(subscriptions.cancelInvoice(invoiceId, request.reason(), authentication.getName()));
	}

	@PostMapping("/invoices/{invoiceId}/payments")
	@PreAuthorize("hasAuthority('can_saas_payment_record')")
	@ResponseStatus(HttpStatus.CREATED)
	public SaasInvoiceResponse recordPayment(@PathVariable UUID invoiceId, @RequestHeader("Idempotency-Key") String idempotencyKey,
		@Valid @RequestBody RecordSaasPaymentRequest request, Authentication authentication) {
		return SaasInvoiceResponse.from(subscriptions.recordPayment(invoiceId, request.toCommand(), idempotencyKey, authentication.getName()));
	}

	@PostMapping("/payments/{paymentId}/reversal")
	@PreAuthorize("hasAuthority('can_saas_payment_record')")
	public SaasInvoiceResponse reversePayment(@PathVariable UUID paymentId,
		@Valid @RequestBody SubscriptionReasonRequest request, Authentication authentication) {
		return SaasInvoiceResponse.from(subscriptions.reversePayment(paymentId, request.reason(), authentication.getName()));
	}
}
