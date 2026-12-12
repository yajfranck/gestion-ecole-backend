package com.galactique.gestionecole.studentimports.application;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import com.galactique.gestionecole.studentimports.domain.StudentImportError.Code;
import com.galactique.gestionecole.schoolclasses.domain.Classroom;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;

/**
 * Retrouve la classe, et si possible la salle, désignées par la colonne « classe » : d’abord une salle
 * (« Sixième A »), puis une classe (« Sixième »), un code de salle seul, enfin une classe suivie d’un groupe dont la
 * salle n’existe pas encore. L’absence de salle n’est pas une erreur ; seule une classe inconnue ou ambiguë l’est.
 */
final class ClassroomResolver {
	record ClassWithRooms(SchoolClass schoolClass, List<Classroom> classrooms) {
	}

	/** Soit {@code schoolClassId}, soit {@code error} est renseigné ; {@code classroom} est null si elle reste à affecter. */
	record Resolution(UUID schoolClassId, Classroom classroom, Code error) {
		private static Resolution withoutClassroom(UUID schoolClassId) {
			return new Resolution(schoolClassId, null, null);
		}

		private static Resolution failed(Code error) {
			return new Resolution(null, null, error);
		}
	}

	/** Groupe court (« A », « B2 ») : un libellé plus long désignerait sans doute une autre classe. */
	private static final Pattern GROUP = Pattern.compile("[a-z0-9]{1,3}");

	private final List<ClassWithRooms> classes;

	ClassroomResolver(List<ClassWithRooms> classes) {
		this.classes = List.copyOf(classes);
	}

	Resolution resolve(String label) {
		String key = ImportText.normalize(label);
		List<Classroom> rooms = new ArrayList<>();
		for (ClassWithRooms item : classes) {
			rooms.addAll(matching(item, room -> matchesRoomLabel(item.schoolClass(), room, key)));
		}
		if (!rooms.isEmpty()) {
			return fromRooms(rooms);
		}
		List<ClassWithRooms> sameClass = classes.stream().filter(item -> matchesClass(item.schoolClass(), key)).toList();
		if (sameClass.size() > 1) {
			return Resolution.failed(Code.AMBIGUOUS_CLASS);
		}
		if (sameClass.size() == 1) {
			List<Classroom> classrooms = sameClass.getFirst().classrooms();
			return classrooms.size() == 1 ? fromRooms(classrooms)
				: Resolution.withoutClassroom(sameClass.getFirst().schoolClass().id());
		}
		for (ClassWithRooms item : classes) {
			rooms.addAll(matching(item, room -> ImportText.normalize(room.code()).equals(key)));
		}
		return rooms.isEmpty() ? fromMissingRoom(key) : fromRooms(rooms);
	}

	private Resolution fromMissingRoom(String key) {
		List<ClassWithRooms> candidates = classes.stream().filter(item -> matchesClassWithGroup(item.schoolClass(), key))
			.toList();
		return switch (candidates.size()) {
			case 0 -> Resolution.failed(Code.UNKNOWN_CLASS);
			case 1 -> Resolution.withoutClassroom(candidates.getFirst().schoolClass().id());
			default -> Resolution.failed(Code.AMBIGUOUS_CLASS);
		};
	}

	private static Resolution fromRooms(List<Classroom> rooms) {
		UUID schoolClassId = rooms.getFirst().schoolClassId();
		if (rooms.size() == 1) {
			return new Resolution(schoolClassId, rooms.getFirst(), null);
		}
		return rooms.stream().allMatch(room -> room.schoolClassId().equals(schoolClassId))
			? Resolution.withoutClassroom(schoolClassId) : Resolution.failed(Code.AMBIGUOUS_CLASS);
	}

	private static List<Classroom> matching(ClassWithRooms item, Predicate<Classroom> filter) {
		return item.classrooms().stream().filter(filter).toList();
	}

	private static boolean matchesRoomLabel(SchoolClass schoolClass, Classroom room, String key) {
		if (ImportText.normalize(room.name()).equals(key)) {
			return true;
		}
		return classLabels(schoolClass).stream().anyMatch(label ->
			ImportText.normalize(label + " " + room.name()).equals(key)
				|| ImportText.normalize(label + " " + room.code()).equals(key));
	}

	private static boolean matchesClass(SchoolClass schoolClass, String key) {
		return classLabels(schoolClass).stream().anyMatch(label -> ImportText.normalize(label).equals(key));
	}

	private static boolean matchesClassWithGroup(SchoolClass schoolClass, String key) {
		// « Première D » ne doit pas désigner la Première C : une classe à série n’est reconnue qu’avec sa série.
		List<String> labels = schoolClass.series() == null ? classLabels(schoolClass)
			: List.of(schoolClass.name() + " " + schoolClass.series());
		return labels.stream().map(label -> ImportText.normalize(label) + " ").anyMatch(prefix ->
			key.startsWith(prefix) && GROUP.matcher(key.substring(prefix.length())).matches());
	}

	private static List<String> classLabels(SchoolClass schoolClass) {
		return schoolClass.series() == null ? List.of(schoolClass.code(), schoolClass.name())
			: List.of(schoolClass.code(), schoolClass.name(), schoolClass.name() + " " + schoolClass.series());
	}
}
