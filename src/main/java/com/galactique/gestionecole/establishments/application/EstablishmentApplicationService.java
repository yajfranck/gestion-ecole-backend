package com.galactique.gestionecole.establishments.application;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.establishments.domain.EstablishmentType;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.tuition.application.TuitionPaymentMethodProvisioningService;

@Service
public class EstablishmentApplicationService {
	private final CallerScopeService callerScope;
	private final EstablishmentRepository establishmentRepository;
	private final EstablishmentEmployeeDeactivation employeeDeactivation;
	private final TuitionPaymentMethodProvisioningService paymentMethodProvisioning;

	public EstablishmentApplicationService(
		EstablishmentRepository establishmentRepository,
		EstablishmentEmployeeDeactivation employeeDeactivation, CallerScopeService callerScope,
		TuitionPaymentMethodProvisioningService paymentMethodProvisioning) {
		this.callerScope = callerScope;
		this.establishmentRepository = establishmentRepository;
		this.employeeDeactivation = employeeDeactivation;
		this.paymentMethodProvisioning = paymentMethodProvisioning;
	}

	@Transactional
	public Establishment create(String code, String name, String city, Set<EstablishmentType> types) {
		requireValidTypes(types);
		Establishment establishment = establishmentRepository.save(code.strip().toUpperCase(Locale.ROOT), name.strip(),
			city == null || city.isBlank() ? null : city.strip(), types);
		paymentMethodProvisioning.provision(establishment.id());
		return establishment;
	}

	@Transactional(readOnly = true)
	public List<Establishment> findAll() {
		return establishmentRepository.findAll();
	}

	@Transactional
	public Establishment lockForLicenseManagement(UUID establishmentId) {
		return establishmentRepository.findByIdForUpdate(establishmentId)
			.orElseThrow(EstablishmentNotFoundException::new);
	}

	@Transactional
	public Establishment update(UUID establishmentId, UpdateEstablishmentCommand command,
		String username) {
		Establishment current = establishmentRepository.findById(establishmentId)
			.filter(Establishment::enabled)
			.orElseThrow(EstablishmentNotFoundException::new);
		callerScope.requireEstablishment(username, establishmentId);

		if (command.types() != null) {
			requireValidTypes(command.types());
		}
		Establishment updated = new Establishment(current.id(),
			command.code() == null ? current.code() : command.code(),
			command.name() == null ? current.name() : command.name(),
			command.city() == null ? current.city() : command.city(),
			command.types() == null ? current.types() : command.types(),
			current.enabled(), current.createdAt(), current.updatedAt());
		try {
			return establishmentRepository.update(establishmentId, updated.code(), updated.name(), updated.city(), updated.types());
		} catch (DataIntegrityViolationException exception) {
			throw new EstablishmentConflictException();
		}
	}

	/**
	 * Un établissement créé ou modifié couvre au moins un cycle scolaire. Il est collège (privé) ou
	 * lycée (public), jamais les deux ; un cumul déjà enregistré reste lisible.
	 */
	private void requireValidTypes(Set<EstablishmentType> types) {
		if (types == null || types.isEmpty()) {
			throw new IllegalArgumentException("At least one establishment type must be provided");
		}
		if (types.contains(EstablishmentType.COLLEGE) && types.contains(EstablishmentType.LYCEE)) {
			throw new IllegalArgumentException("COLLEGE (private) and LYCEE (public) cannot be combined");
		}
	}

	/** Rouvre l'établissement et les employés que sa fermeture avait désactivés, dans la même transaction. */
	@Transactional
	public ReactivatedEstablishment reactivate(UUID id) {
		Establishment establishment = establishmentRepository.findByIdForUpdate(id)
			.orElseThrow(EstablishmentNotFoundException::new);
		if (establishment.enabled()) {
			return new ReactivatedEstablishment(establishment, 0, 0);
		}
		Establishment enabled = establishmentRepository.enable(id);
		var employees = employeeDeactivation.reactivateEmployeesForEstablishment(id);
		return new ReactivatedEstablishment(enabled, employees.reactivated(), employees.skipped());
	}

	@Transactional
	public void deactivate(UUID id) {
		Establishment establishment = establishmentRepository.findByIdForUpdate(id)
			.orElseThrow(EstablishmentNotFoundException::new);
		if (establishment.enabled()) {
			establishmentRepository.disable(id);
			employeeDeactivation.disableEmployeeForEstablishment(id);
		}
	}
}
