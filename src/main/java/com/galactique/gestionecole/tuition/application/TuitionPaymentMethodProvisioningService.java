package com.galactique.gestionecole.tuition.application;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.tuition.domain.DefaultTuitionPaymentMethod;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

/** Initializes the establishment catalogue without overwriting later user choices. */
@Service
public class TuitionPaymentMethodProvisioningService {
	private final EstablishmentRepository establishments;
	private final TuitionRepository tuition;

	public TuitionPaymentMethodProvisioningService(EstablishmentRepository establishments, TuitionRepository tuition) {
		this.establishments = establishments;
		this.tuition = tuition;
	}

	@Transactional
	public void provision(UUID establishmentId) {
		establishments.findByIdForUpdate(establishmentId).orElseThrow(TuitionNotFoundException::new);
		for (var method : DefaultTuitionPaymentMethod.values()) {
			tuition.addPaymentMethodIfAbsent(establishmentId, method.name(), method.label());
		}
	}
}
