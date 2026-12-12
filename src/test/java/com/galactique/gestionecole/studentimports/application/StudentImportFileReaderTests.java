package com.galactique.gestionecole.studentimports.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StudentImportFileReaderTests {
	private static final String HEADER = "nom_eleve;prenom_eleve;classe;nom_tuteur;prenom_tuteur";

	@Test
	void readsTheFileExportedByAFrenchExcel() {
		String text = "Nom élève;Prénom élève;Date naissance;Classe;Nom tuteur;Prénom tuteur;Type tuteur;;\r\n"
			+ "Ngo Bassa;Zoé;05/03/2015;Sixième A;Ngo Bassa;Hélène;Mère;;\r\n;;;;;;;;\r\n";

		List<StudentImportRow> rows = StudentImportFileReader.read(text.getBytes(Charset.forName("windows-1252")));

		assertEquals(1, rows.size());
		assertEquals(2, rows.getFirst().line());
		assertEquals("Zoé", rows.getFirst().get(StudentImportColumn.STUDENT_FIRST_NAME));
		assertEquals("Mère", rows.getFirst().get(StudentImportColumn.GUARDIAN_RELATIONSHIP));
		assertNull(rows.getFirst().get(StudentImportColumn.GUARDIAN_EMAIL));
	}

	@Test
	void readsQuotedCommaSeparatedValuesAndKeepsPhysicalLineNumbers() {
		String text = "﻿" + HEADER.replace(';', ',') + "\n\"Doe, \"\"JD\"\"\",\"John\nPaul\",6A,Doe,Jane\nRoe,Ann,6A,Roe,Al,extra\n";

		List<StudentImportRow> rows = StudentImportFileReader.read(text.getBytes(StandardCharsets.UTF_8));

		assertEquals("Doe, \"JD\"", rows.get(0).get(StudentImportColumn.STUDENT_LAST_NAME));
		assertEquals("John\nPaul", rows.get(0).get(StudentImportColumn.STUDENT_FIRST_NAME));
		assertEquals(4, rows.get(1).line());
		assertTrue(rows.get(1).tooManyColumns());
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "  \n ", HEADER, "nom_eleve;classe\nDoe;6A", HEADER + ";nationalite\nDoe;Jo;6A;Doe;Al;CM",
		HEADER + ";classe\nDoe;Jo;6A;Doe;Al;6B", HEADER + "\n\"Doe;Jo;6A;Doe;Al", HEADER + "\n\"Doe\"x;Jo;6A;Doe;Al",
		"PK\u0000\u0000"})
	void rejectsFilesThatAreNotAStudentList(String text) {
		assertThrows(InvalidStudentImportFileException.class,
			() -> StudentImportFileReader.read(text.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	void limitsTheNumberOfStudentsAndTheFileSize() {
		String row = "\nDoe;Jo;6A;Doe;Al";
		assertEquals(500, StudentImportFileReader.read((HEADER + row.repeat(500)).getBytes(StandardCharsets.UTF_8)).size());
		assertThrows(InvalidStudentImportFileException.class,
			() -> StudentImportFileReader.read((HEADER + row.repeat(501)).getBytes(StandardCharsets.UTF_8)));
		assertThrows(InvalidStudentImportFileException.class,
			() -> StudentImportFileReader.read(new byte[StudentImportFileReader.MAX_BYTES + 1]));
	}
}
