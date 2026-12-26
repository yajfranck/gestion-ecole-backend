package com.galactique.gestionecole.remotesessions.domain;

import java.util.List;

public record RemoteSessionPage<T>(List<T> content, int page, int size, long totalElements) {
	public RemoteSessionPage {
		content = List.copyOf(content);
	}
}
