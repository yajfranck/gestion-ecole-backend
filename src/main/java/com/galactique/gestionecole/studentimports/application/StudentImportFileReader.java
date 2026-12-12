package com.galactique.gestionecole.studentimports.application;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.galactique.gestionecole.studentimports.application.CsvParser.CsvRecord;

/** Transforme un fichier CSV, y compris enregistré par un Excel français, en lignes nommées. */
final class StudentImportFileReader {
	static final int MAX_ROWS = 500;
	static final int MAX_BYTES = 1024 * 1024;

	private StudentImportFileReader() {
	}

	static List<StudentImportRow> read(byte[] content) {
		if (content.length > MAX_BYTES) {
			throw new InvalidStudentImportFileException("Le fichier dépasse la taille maximale de 1 Mo");
		}
		String text = decode(content);
		if (text.isBlank()) {
			throw new InvalidStudentImportFileException("Le fichier est vide");
		}
		if (text.indexOf('\0') >= 0) {
			throw new InvalidStudentImportFileException("Le fichier n’est pas un CSV ; enregistrez le tableur au format CSV");
		}
		List<CsvRecord> records = CsvParser.parse(text, delimiter(text)).stream()
			.filter(record -> !record.isBlank()).toList();
		List<StudentImportColumn> columns = columns(records.getFirst());
		if (records.size() == 1) {
			throw new InvalidStudentImportFileException("Le fichier ne contient aucun élève");
		}
		if (records.size() - 1 > MAX_ROWS) {
			throw new InvalidStudentImportFileException("Le fichier dépasse la limite de " + MAX_ROWS + " élèves par import");
		}
		return records.stream().skip(1).map(record -> toRow(record, columns)).toList();
	}

	/** UTF-8 (avec ou sans BOM), sinon Windows-1252, encodage CSV par défaut d’Excel en français. */
	private static String decode(byte[] content) {
		String text;
		try {
			text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
		} catch (CharacterCodingException exception) {
			text = new String(content, Charset.forName("windows-1252"));
		}
		return (text.startsWith("﻿") ? text.substring(1) : text).replace("\r\n", "\n").replace('\r', '\n');
	}

	private static char delimiter(String text) {
		String header = text.lines().filter(line -> !line.isBlank()).findFirst().orElseThrow();
		char best = ';';
		for (char candidate : new char[] {',', '\t'}) {
			if (count(header, candidate) > count(header, best)) {
				best = candidate;
			}
		}
		return best;
	}

	private static long count(String text, char searched) {
		return text.chars().filter(character -> character == searched).count();
	}

	/** Une colonne inconnue est refusée : une faute de frappe sur une colonne facultative perdrait ses données. */
	private static List<StudentImportColumn> columns(CsvRecord header) {
		List<String> names = new ArrayList<>(header.fields());
		while (names.getLast().isBlank()) {
			names.removeLast();
		}
		List<StudentImportColumn> columns = new ArrayList<>();
		for (String name : names) {
			StudentImportColumn column = StudentImportColumn.fromHeader(name)
				.orElseThrow(() -> new InvalidStudentImportFileException("Colonne inconnue « " + abbreviate(name)
					+ " » ; colonnes acceptées : " + headers(Arrays.asList(StudentImportColumn.values()))));
			if (columns.contains(column)) {
				throw new InvalidStudentImportFileException("Colonne en double : " + column.header());
			}
			columns.add(column);
		}
		var missing = EnumSet.allOf(StudentImportColumn.class);
		missing.removeIf(column -> !column.required() || columns.contains(column));
		if (!missing.isEmpty()) {
			throw new InvalidStudentImportFileException("Colonnes obligatoires absentes : " + headers(missing));
		}
		return columns;
	}

	private static StudentImportRow toRow(CsvRecord record, List<StudentImportColumn> columns) {
		Map<StudentImportColumn, String> values = new EnumMap<>(StudentImportColumn.class);
		boolean tooManyColumns = false;
		for (int index = 0; index < record.fields().size(); index++) {
			String value = record.fields().get(index).strip();
			if (value.isEmpty()) {
				continue;
			}
			if (index < columns.size()) {
				values.put(columns.get(index), value);
			} else {
				tooManyColumns = true;
			}
		}
		return new StudentImportRow(record.line(), values, tooManyColumns);
	}

	private static String headers(Iterable<StudentImportColumn> columns) {
		List<StudentImportColumn> all = new ArrayList<>();
		columns.forEach(all::add);
		return all.stream().map(StudentImportColumn::header).collect(Collectors.joining(", "));
	}

	private static String abbreviate(String value) {
		return value.length() <= 40 ? value.strip() : value.substring(0, 40) + "…";
	}
}
