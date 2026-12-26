package com.galactique.gestionecole.tuition.domain;

import java.time.Instant;
import java.util.UUID;

public record TuitionFeeType(UUID id, UUID establishmentId, String code, String name,
	boolean enabled, boolean system, Instant createdAt, Instant updatedAt, int paymentPriority, boolean paymentBlocking,
	boolean certificateRequired) {
	public TuitionFeeType(UUID id, UUID establishmentId, String code, String name, boolean enabled, boolean system, Instant createdAt, Instant updatedAt) {
		this(id, establishmentId, code, name, enabled, system, createdAt, updatedAt, 1, true, false);
	}
}
