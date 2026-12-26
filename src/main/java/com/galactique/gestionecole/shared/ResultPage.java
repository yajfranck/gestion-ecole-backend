package com.galactique.gestionecole.shared;

import java.util.List;
import java.util.function.Function;

/** Page d’un résultat filtré et trié par la base ; {@code totalElements} compte tout le résultat. */
public record ResultPage<T>(List<T> content, int page, int size, long totalElements) {
	public static final int MAX_SIZE = 100;
	public static final int MAX_SEARCH_LENGTH = 100;

	/** Correspondance entre lettres accentuées et lettres simples, une pour une. */
	private static final String ACCENTED = "àâäáãéèêëíìîïóòôöõúùûüçñÿ";
	private static final String PLAIN = "aaaaaeeeeiiiiooooouuuucny";
	/** Commence par une espace : un bloc de texte Java supprime celle qui le termine. À placer autour d’une colonne pour ignorer casse et accents : {@code FOLD + colonne + UNFOLD}, en SQL. */
	public static final String FOLD = " TRANSLATE(LOWER(";
	public static final String UNFOLD = "), '" + ACCENTED + "', '" + PLAIN + "')";
	/** Équivalents JPQL ; la conversion donne à Hibernate le type du résultat. */
	public static final String JPQL_FOLD = " cast(function('translate', lower(";
	public static final String JPQL_UNFOLD = UNFOLD + " as string)";

	public ResultPage {
		content = List.copyOf(content);
	}

	public <R> ResultPage<R> map(Function<T, R> mapper) {
		return new ResultPage<>(content.stream().map(mapper).toList(), page, size, totalElements);
	}

	/** Vrai si la page et sa taille sont acceptables et si la recherche n’est pas trop longue. */
	public static boolean accepts(int page, int size, String search) {
		return page >= 0 && size >= 1 && size <= MAX_SIZE && (search == null || search.strip().length() <= MAX_SEARCH_LENGTH);
	}

	/** Motif LIKE en minuscules et sans accent, à utiliser avec {@link #FOLD} et {@code ESCAPE '!'} : les jokers saisis sont recherchés littéralement. */
	public static String pattern(String search) {
		var text = new StringBuilder(java.text.Normalizer.normalize(search == null ? "" : search.strip(), java.text.Normalizer.Form.NFC)
			.toLowerCase(java.util.Locale.ROOT));
		for (int index = 0; index < text.length(); index++) {
			int letter = ACCENTED.indexOf(text.charAt(index));
			if (letter >= 0) { text.setCharAt(index, PLAIN.charAt(letter)); }
		}
		return "%" + text.toString()
			.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
	}
}
