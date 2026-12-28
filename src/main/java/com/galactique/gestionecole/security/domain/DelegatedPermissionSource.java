package com.galactique.gestionecole.security.domain;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Droits confiés nommément à un employé, en plus de ceux de ses rôles. Ils ne peuvent pas être retransmis. */
public interface DelegatedPermissionSource {
	Set<String> findPermissions(Collection<UUID> employeeIds);
}
