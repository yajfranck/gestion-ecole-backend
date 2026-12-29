package com.galactique.gestionecole.assessments.domain;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Règles de notation d'une année, choisies par l'école. */
public record GradingSettings(BigDecimal scale, BigDecimal passingAverage, List<Mention> mentions, List<Term> terms) {
	public record Mention(BigDecimal minimum, String label) { }

	/** Trimestre : moyenne pondérée de ses périodes. */
	public record Term(UUID id, String name, List<WeightedPeriod> periods) { }

	public record WeightedPeriod(UUID periodId, BigDecimal weight) { }

	public GradingSettings {
		mentions = mentions.stream().sorted(Comparator.comparing(Mention::minimum).reversed()).toList();
		terms = List.copyOf(terms);
	}

	/** Point de départ usuel, que l'école adapte ; ce n'est pas un barème officiel. */
	public static GradingSettings defaults(List<Term> terms) {
		return new GradingSettings(new BigDecimal("20"), new BigDecimal("10"), List.of(new Mention(new BigDecimal("16"), "Très bien"),
			new Mention(new BigDecimal("14"), "Bien"), new Mention(new BigDecimal("12"), "Assez bien"),
			new Mention(new BigDecimal("10"), "Passable"), new Mention(BigDecimal.ZERO, "Insuffisant")), terms);
	}

	public String mention(BigDecimal average) {
		return average == null ? null : mentions.stream().filter(mention -> average.compareTo(mention.minimum()) >= 0)
			.map(Mention::label).findFirst().orElse(null);
	}
}
