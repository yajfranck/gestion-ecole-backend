package com.galactique.gestionecole.students.domain;

import java.util.List;

public record StudentPage(List<Student> content, int page, int size, long totalElements) {
	public StudentPage {
		content = List.copyOf(content);
	}
}
