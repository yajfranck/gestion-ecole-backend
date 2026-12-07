package com.galactique.gestionecole.tuition.domain;

import java.util.UUID;

public record TuitionFeeTypeDraft(UUID establishmentId, String code, String name, boolean system) {
	public TuitionFeeTypeDraft(UUID establishmentId, String code, String name) {
		this(establishmentId, code, name, false);
	}
}
