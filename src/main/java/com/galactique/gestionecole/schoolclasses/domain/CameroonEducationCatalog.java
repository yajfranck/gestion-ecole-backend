package com.galactique.gestionecole.schoolclasses.domain;

import java.util.List;
import java.util.Map;

import com.galactique.gestionecole.establishments.domain.EstablishmentType;

/**
 * Classes et matières de référence du Cameroun, par cycle scolaire. Ce catalogue sert uniquement
 * d’amorçage à la création d’un établissement : l’administrateur reste libre d’ajouter, modifier
 * ou archiver ensuite ses classes et ses matières.
 *
 * <p>Les deux sous-systèmes gardent leurs propres codes de matières : un établissement bilingue
 * reçoit {@code FRANCAIS} et {@code ENGLISH} côte à côte plutôt qu’une matière fusionnée, car les
 * programmes diffèrent.</p>
 *
 * <p>Collège et lycée proposent les mêmes classes, de la Sixième à la Terminale : le collège relève
 * du secteur privé, le lycée du secteur public. Les matières, elles, suivent le niveau de la classe.</p>
 */
public final class CameroonEducationCatalog {
	/** Une entrée de référence : un code stable et son libellé. */
	public record CatalogEntry(String code, String name) {
	}

	/** Des classes de même niveau, qui partagent les mêmes matières. */
	public record ClassGroup(List<CatalogEntry> classes, List<CatalogEntry> subjects) {
	}

	private static final CatalogEntry FRANCAIS = new CatalogEntry("FRANCAIS", "Français");
	private static final CatalogEntry ANGLAIS = new CatalogEntry("ANGLAIS", "Anglais");
	private static final CatalogEntry MATHS = new CatalogEntry("MATHS", "Mathématiques");
	private static final CatalogEntry HG = new CatalogEntry("HG", "Histoire-Géographie");
	private static final CatalogEntry ECM = new CatalogEntry("ECM", "Éducation à la Citoyenneté et à la Morale");
	private static final CatalogEntry EPS = new CatalogEntry("EPS", "Éducation Physique et Sportive");
	private static final CatalogEntry SVT = new CatalogEntry("SVT", "Sciences de la Vie et de la Terre");
	private static final CatalogEntry INFO = new CatalogEntry("INFO", "Informatique");
	private static final CatalogEntry LV2 = new CatalogEntry("LV2", "Langue Vivante 2");
	private static final CatalogEntry ARTS = new CatalogEntry("ARTS", "Arts Plastiques");

	private static final CatalogEntry ENGLISH = new CatalogEntry("ENGLISH", "English Language");
	private static final CatalogEntry FRENCH = new CatalogEntry("FRENCH", "French");
	private static final CatalogEntry MATHEMATICS = new CatalogEntry("MATHEMATICS", "Mathematics");
	private static final CatalogEntry HISTORY = new CatalogEntry("HISTORY", "History");
	private static final CatalogEntry GEOGRAPHY = new CatalogEntry("GEOGRAPHY", "Geography");
	private static final CatalogEntry CITIZENSHIP = new CatalogEntry("CITIZENSHIP", "Citizenship Education");
	private static final CatalogEntry PE = new CatalogEntry("PE", "Physical Education");
	private static final CatalogEntry ICT = new CatalogEntry("ICT", "Information and Communication Technology");
	private static final CatalogEntry BIOLOGY = new CatalogEntry("BIOLOGY", "Biology");
	private static final CatalogEntry PHYSICS = new CatalogEntry("PHYSICS", "Physics");
	private static final CatalogEntry CHEMISTRY = new CatalogEntry("CHEMISTRY", "Chemistry");
	private static final CatalogEntry LITERATURE = new CatalogEntry("LITERATURE", "Literature in English");

	private static final ClassGroup LOWER_SECONDARY = new ClassGroup(
		List.of(
			new CatalogEntry("6EME", "Sixième"),
			new CatalogEntry("5EME", "Cinquième"),
			new CatalogEntry("4EME", "Quatrième"),
			new CatalogEntry("3EME", "Troisième")),
		List.of(
			FRANCAIS, ANGLAIS, MATHS, SVT,
			new CatalogEntry("PCT", "Physique-Chimie-Technologie"),
			HG, ECM, EPS, INFO, LV2));

	private static final ClassGroup UPPER_SECONDARY = new ClassGroup(
		List.of(
			new CatalogEntry("2NDE", "Seconde"),
			new CatalogEntry("1ERE", "Première"),
			new CatalogEntry("TLE", "Terminale")),
		List.of(
			FRANCAIS, ANGLAIS, MATHS, SVT,
			new CatalogEntry("PHYSIQUE", "Physique"),
			new CatalogEntry("CHIMIE", "Chimie"),
			new CatalogEntry("PHILO", "Philosophie"),
			HG, ECM, EPS, INFO, LV2));

	/** Commun au collège (privé) et au lycée (public). */
	private static final List<ClassGroup> FRANCOPHONE_SECONDARY = List.of(LOWER_SECONDARY, UPPER_SECONDARY);

	private static final Map<EstablishmentType, List<ClassGroup>> GROUPS = Map.of(
		EstablishmentType.MATERNELLE, List.of(new ClassGroup(
			List.of(
				new CatalogEntry("PS", "Petite Section"),
				new CatalogEntry("MS", "Moyenne Section"),
				new CatalogEntry("GS", "Grande Section")),
			List.of(
				new CatalogEntry("LANGAGE", "Langage"),
				new CatalogEntry("GRAPHISME", "Graphisme et Écriture"),
				new CatalogEntry("MATH-INIT", "Initiation Mathématique"),
				new CatalogEntry("EVEIL", "Éveil Scientifique"),
				ARTS, EPS))),
		EstablishmentType.PRIMAIRE, List.of(new ClassGroup(
			List.of(
				new CatalogEntry("SIL", "SIL"),
				new CatalogEntry("CP", "Cours Préparatoire"),
				new CatalogEntry("CE1", "Cours Élémentaire 1"),
				new CatalogEntry("CE2", "Cours Élémentaire 2"),
				new CatalogEntry("CM1", "Cours Moyen 1"),
				new CatalogEntry("CM2", "Cours Moyen 2")),
			List.of(
				FRANCAIS, ANGLAIS, MATHS,
				new CatalogEntry("SCIENCES", "Sciences d’Observation"),
				HG, ECM, EPS, ARTS,
				new CatalogEntry("TIC", "Technologies de l’Information et de la Communication")))),
		EstablishmentType.COLLEGE, FRANCOPHONE_SECONDARY,
		EstablishmentType.LYCEE, FRANCOPHONE_SECONDARY,
		EstablishmentType.NURSERY, List.of(new ClassGroup(
			List.of(
				new CatalogEntry("NUR1", "Nursery 1"),
				new CatalogEntry("NUR2", "Nursery 2")),
			List.of(
				new CatalogEntry("LANGUAGE", "Language"),
				new CatalogEntry("NUMBERS", "Numbers"),
				new CatalogEntry("ENVIRONMENT", "Environmental Studies"),
				new CatalogEntry("ARTS-CRAFTS", "Arts and Crafts"),
				PE))),
		EstablishmentType.PRIMARY, List.of(new ClassGroup(
			List.of(
				new CatalogEntry("CLASS1", "Class 1"),
				new CatalogEntry("CLASS2", "Class 2"),
				new CatalogEntry("CLASS3", "Class 3"),
				new CatalogEntry("CLASS4", "Class 4"),
				new CatalogEntry("CLASS5", "Class 5"),
				new CatalogEntry("CLASS6", "Class 6")),
			List.of(
				ENGLISH, FRENCH, MATHEMATICS,
				new CatalogEntry("SCIENCE", "Science"),
				HISTORY, GEOGRAPHY, CITIZENSHIP, PE, ICT,
				new CatalogEntry("ARTS-CRAFTS", "Arts and Crafts")))),
		EstablishmentType.SECONDARY, List.of(new ClassGroup(
			List.of(
				new CatalogEntry("FORM1", "Form 1"),
				new CatalogEntry("FORM2", "Form 2"),
				new CatalogEntry("FORM3", "Form 3"),
				new CatalogEntry("FORM4", "Form 4"),
				new CatalogEntry("FORM5", "Form 5")),
			List.of(
				ENGLISH, FRENCH, MATHEMATICS, BIOLOGY, PHYSICS, CHEMISTRY,
				HISTORY, GEOGRAPHY, CITIZENSHIP, PE, ICT, LITERATURE))),
		EstablishmentType.HIGH_SCHOOL, List.of(new ClassGroup(
			List.of(
				new CatalogEntry("LSIXTH", "Lower Sixth"),
				new CatalogEntry("USIXTH", "Upper Sixth")),
			List.of(
				ENGLISH, FRENCH, MATHEMATICS, BIOLOGY, PHYSICS, CHEMISTRY,
				HISTORY, GEOGRAPHY, ICT, LITERATURE,
				new CatalogEntry("PHILOSOPHY", "Philosophy"),
				new CatalogEntry("ECONOMICS", "Economics")))));

	private CameroonEducationCatalog() {
	}

	public static List<ClassGroup> classGroupsFor(EstablishmentType type) {
		return GROUPS.getOrDefault(type, List.of());
	}
}
