package com.galactique.gestionecole.tuition.api.controller;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.shared.api.dto.PageResponse;
import com.galactique.gestionecole.tuition.api.dto.CashClosingDtos.CashClosingResponse;
import com.galactique.gestionecole.tuition.api.dto.CashClosingDtos.CloseRequest;
import com.galactique.gestionecole.tuition.api.dto.CashClosingDtos.OpenDeskResponse;
import com.galactique.gestionecole.tuition.api.dto.CashClosingDtos.VerificationRequest;
import com.galactique.gestionecole.tuition.application.CashClosingService;
import jakarta.validation.Valid;

/** Chaque caissier clôture sa propre caisse ; une autre personne contresigne. */
@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/cash-closings")
public class CashClosingController {
	private final CashClosingService closings;

	public CashClosingController(CashClosingService closings) {
		this.closings = closings;
	}

	@GetMapping("/current")
	@PreAuthorize("hasAuthority('can_payment_closing_create')")
	public OpenDeskResponse getOpenCashDesk(@PathVariable UUID establishmentId, Authentication authentication) {
		return OpenDeskResponse.from(closings.current(establishmentId, actor(authentication)));
	}

	@PostMapping
	@PreAuthorize("hasAuthority('can_payment_closing_create')")
	@ResponseStatus(HttpStatus.CREATED)
	public CashClosingResponse closeCashDesk(@PathVariable UUID establishmentId, @Valid @RequestBody CloseRequest request,
		Authentication authentication) {
		return CashClosingResponse.from(closings.close(establishmentId, request.toCounts(), request.comment(), actor(authentication)),
			authentication.getName());
	}

	@GetMapping
	@PreAuthorize("hasAuthority('can_payment_closing_read') or hasAuthority('can_payment_closing_create')")
	public PageResponse<CashClosingResponse> searchCashClosings(@PathVariable UUID establishmentId,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
		@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
		@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size, Authentication authentication) {
		boolean all = authentication.getAuthorities().stream().anyMatch(item -> "can_payment_closing_read".equals(item.getAuthority()));
		return PageResponse.of(closings.search(establishmentId, from, to, page, size, all, actor(authentication))
			.map(closing -> CashClosingResponse.from(closing, authentication.getName())));
	}

	@PostMapping("/{closingId}/verification")
	@PreAuthorize("hasAuthority('can_payment_closing_verify')")
	public CashClosingResponse verifyCashClosing(@PathVariable UUID establishmentId, @PathVariable UUID closingId,
		@Valid @RequestBody VerificationRequest request, Authentication authentication) {
		return CashClosingResponse.from(closings.verify(establishmentId, closingId, request.comment(), actor(authentication)),
			authentication.getName());
	}

	private static EmployeeActor actor(Authentication authentication) { return new EmployeeActor(authentication.getName()); }
}
