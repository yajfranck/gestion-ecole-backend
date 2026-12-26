package com.galactique.gestionecole.communication.api.dto;

import java.util.function.Function;

import com.galactique.gestionecole.communication.domain.Slice;
import com.galactique.gestionecole.shared.api.dto.PageResponse;

public final class CommunicationPages {
	private CommunicationPages() {
	}

	public static <T, R> PageResponse<R> of(Slice<T> slice, Function<T, R> mapper) {
		return PageResponse.of(slice.content().stream().map(mapper).toList(), slice.page(), slice.size(), slice.totalElements());
	}
}
