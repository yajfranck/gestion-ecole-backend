package com.galactique.gestionecole.communication.domain;

import java.util.List;

/** Page déjà bornée en base, avec le total du résultat complet. */
public record Slice<T>(List<T> content, int page, int size, long totalElements) {
	public Slice {
		content = List.copyOf(content);
	}
}
