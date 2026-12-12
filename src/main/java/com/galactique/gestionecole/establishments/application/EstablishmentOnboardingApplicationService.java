package com.galactique.gestionecole.establishments.application;

import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.employees.application.CreateEmployeeCommand;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.application.EmployeeApplicationService;
import com.galactique.gestionecole.establishments.api.dto.OnboardEstablishmentRequest;
import com.galactique.gestionecole.positions.application.PositionApplicationService;
import com.galactique.gestionecole.schoolclasses.application.SchoolCatalogProvisioningService;

@Service
public class EstablishmentOnboardingApplicationService {
	private static final String ADMINISTRATOR_POSITION_NAME = "School Administrator";

	private final EstablishmentApplicationService establishmentApplicationService;
	private final PositionApplicationService positionApplicationService;
	private final EmployeeApplicationService employeeApplicationService;
	private final SchoolCatalogProvisioningService schoolCatalogProvisioningService;

	public EstablishmentOnboardingApplicationService(
		EstablishmentApplicationService establishmentApplicationService,
		PositionApplicationService positionApplicationService,
		EmployeeApplicationService employeeApplicationService,
		SchoolCatalogProvisioningService schoolCatalogProvisioningService) {
		this.establishmentApplicationService = establishmentApplicationService;
		this.positionApplicationService = positionApplicationService;
		this.employeeApplicationService = employeeApplicationService;
		this.schoolCatalogProvisioningService = schoolCatalogProvisioningService;
	}

	@Transactional
	public OnboardedEstablishment onboard(OnboardEstablishmentRequest request, String initiatedBy) {
		var establishment = establishmentApplicationService.create(request.code(), request.name(), request.city(), request.types());
		// Classes et matières du Cameroun amorcées dans la même transaction que l'établissement.
		schoolCatalogProvisioningService.provision(establishment.id(), request.types());
		EmployeeActor onboardingActor = new EmployeeActor(initiatedBy);
		var position = positionApplicationService.create(establishment.id(), ADMINISTRATOR_POSITION_NAME,
			Set.of("ESTABLISHMENT_ADMIN"), onboardingActor);
		var administrator = request.administrator();
		var employee = employeeApplicationService.invite(new CreateEmployeeCommand(
			administrator.employeeNumber(), administrator.firstName(), administrator.lastName(),
			administrator.email(), position.id(), Set.of()), onboardingActor);
		return new OnboardedEstablishment(establishment, employee.id(), employee.userAccountId() != null);
	}
}
