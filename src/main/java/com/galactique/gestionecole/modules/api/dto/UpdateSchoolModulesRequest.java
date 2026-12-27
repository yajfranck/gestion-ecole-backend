package com.galactique.gestionecole.modules.api.dto;

import java.util.Set;
import java.util.UUID;

import com.galactique.gestionecole.modules.domain.SchoolModule;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** {@code enabledModules} et {@code disabledModules} sont facultatifs ; un module absent des deux ne change pas. */
public record UpdateSchoolModulesRequest(
	@NotEmpty @Size(max = 200) Set<@NotNull UUID> establishmentIds,
	Set<@NotNull SchoolModule> enabledModules,
	Set<@NotNull SchoolModule> disabledModules) {
	public UpdateSchoolModulesRequest {
		enabledModules = enabledModules == null ? Set.of() : enabledModules;
		disabledModules = disabledModules == null ? Set.of() : disabledModules;
	}
}
