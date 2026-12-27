package com.galactique.gestionecole.modules.api.dto;

import java.util.List;
import java.util.UUID;

import com.galactique.gestionecole.modules.application.SchoolModuleService.SchoolModules;
import com.galactique.gestionecole.modules.domain.SchoolModule;

/** {@code licensed} : l'offre de licence active inclut le module. Il n'est utilisable que s'il est aussi {@code enabled}. */
public record SchoolModulesResponse(UUID establishmentId, String establishmentCode, String establishmentName,
	List<ModuleResponse> modules) {
	public record ModuleResponse(SchoolModule module, boolean enabled, boolean licensed) { }

	public static SchoolModulesResponse from(SchoolModules item) {
		return new SchoolModulesResponse(item.school().id(), item.school().code(), item.school().name(), item.modules().stream()
			.map(state -> new ModuleResponse(state.module(), state.enabled(), state.licensed())).toList());
	}
}
