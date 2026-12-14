package com.galactique.gestionecole.schoolclasses.domain;

import java.util.List;

public record SubjectPage(List<Subject> content, int page, int size, long totalElements) {
	public SubjectPage {
		content = List.copyOf(content);
	}
}
