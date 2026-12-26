package com.galactique.gestionecole.security.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Droits transmis au client pour adapter l'interface. Le serveur relit toujours les droits en base : cet instantané
 * n'accorde rien par lui-même.
 */
public record AuthorizationSnapshot(List<String> permissions, boolean platformScope, List<String> platformPermissions,
	Map<UUID, List<String>> establishmentPermissions) {
}
