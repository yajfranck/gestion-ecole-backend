package com.galactique.gestionecole.shared.api.dto;

import java.util.List;

/** Enveloppe générique des réponses paginées de l’API. */
public record PageResponse<T>(List<T> content, int page, boolean first, boolean last,
	long totalElements, int totalPages) {
	public PageResponse {
		content = List.copyOf(content);
	}

	public static <T> PageResponse<T> of(com.galactique.gestionecole.shared.ResultPage<T> result) {
		return of(result.content(), result.page(), result.size(), result.totalElements());
	}

	public static <T> PageResponse<T> of(List<T> content, int page, int size, long totalElements) {
		// Une page vide renvoie 0 page au total ; `last` reste vrai pour ne pas inviter à paginer davantage.
		int totalPages = (int) ((totalElements + size - 1) / size);
		return new PageResponse<>(content, page, page == 0, page >= totalPages - 1, totalElements, totalPages);
	}
}
