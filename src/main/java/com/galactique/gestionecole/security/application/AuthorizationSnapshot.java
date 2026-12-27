package com.galactique.gestionecole.security.application;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.galactique.gestionecole.modules.domain.SchoolModule;

/**
 * Droits transmis au client pour adapter l'interface. Le serveur relit toujours les droits en base : cet instantané
 * n'accorde rien par lui-même. {@code disabledModules} ne cite que les écoles ayant un module coupé.
 */
public record AuthorizationSnapshot(List<String> permissions, boolean platformScope, List<String> platformPermissions,
	Map<UUID, List<String>> establishmentPermissions, Map<UUID, Set<SchoolModule>> disabledModules) {
}
