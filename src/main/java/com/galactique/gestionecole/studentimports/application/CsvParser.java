package com.galactique.gestionecole.studentimports.application;

import java.util.ArrayList;
import java.util.List;

/** Lecteur CSV (RFC 4180) : champs entre guillemets, guillemets doublés, séparateur et retours à la ligne cités. */
final class CsvParser {
	record CsvRecord(int line, List<String> fields) {
		boolean isBlank() {
			return fields.stream().allMatch(String::isBlank);
		}
	}

	private CsvParser() {
	}

	static List<CsvRecord> parse(String text, char delimiter) {
		List<CsvRecord> records = new ArrayList<>();
		List<String> fields = new ArrayList<>();
		StringBuilder field = new StringBuilder();
		boolean quoted = false;
		boolean closed = false;
		int line = 1;
		int recordLine = 1;
		for (int index = 0; index < text.length(); index++) {
			char current = text.charAt(index);
			if (quoted) {
				if (current != '"') {
					field.append(current);
					line += current == '\n' ? 1 : 0;
				} else if (index + 1 < text.length() && text.charAt(index + 1) == '"') {
					field.append('"');
					index++;
				} else {
					quoted = false;
					closed = true;
				}
			} else if (current == delimiter) {
				fields.add(field.toString());
				field.setLength(0);
				closed = false;
			} else if (current == '\n') {
				fields.add(field.toString());
				records.add(new CsvRecord(recordLine, fields));
				fields = new ArrayList<>();
				field.setLength(0);
				closed = false;
				recordLine = ++line;
			} else if (current == '"' && !closed && field.toString().isBlank()) {
				field.setLength(0);
				quoted = true;
			} else if (closed && !Character.isWhitespace(current)) {
				throw malformed(recordLine);
			} else if (!closed) {
				field.append(current);
			}
		}
		if (quoted) {
			throw malformed(recordLine);
		}
		fields.add(field.toString());
		records.add(new CsvRecord(recordLine, fields));
		return records;
	}

	private static InvalidStudentImportFileException malformed(int line) {
		return new InvalidStudentImportFileException("Guillemets mal formés dans l’enregistrement débutant ligne " + line);
	}
}
