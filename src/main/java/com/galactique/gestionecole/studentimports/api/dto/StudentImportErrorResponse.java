package com.galactique.gestionecole.studentimports.api.dto;

import com.galactique.gestionecole.studentimports.domain.StudentImportError;

public record StudentImportErrorResponse(int line, String column, String code, String message) {
	static StudentImportErrorResponse from(StudentImportError error) {
		return new StudentImportErrorResponse(error.line(), error.column(), error.code().name(), error.message());
	}
}
