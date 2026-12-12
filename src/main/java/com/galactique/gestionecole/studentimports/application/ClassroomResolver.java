package com.galactique.gestionecole.studentimports.application;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import com.galactique.gestionecole.studentimports.domain.StudentImportError.Code;
import com.galactique.gestionecole.schoolclasses.domain.Classroom;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;

/**
 * Retrouve la salle désignée par la colonne « classe » : d’abord une salle (« Sixième A »), puis une classe ne
 * possédant qu’une salle active (« Sixième »), enfin un code de salle seul. Une désignation ambiguë est refusée.
 */
final class ClassroomResolver {
	record ClassWithRooms(SchoolClass schoolClass, List<Classroom> classrooms) {
	}

	/** Soit {@code classroom}, soit {@code error} est renseigné. */
	record Resolution(Classroom classroom, Code error) {
	}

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
			return unique(rooms);
		}
		List<ClassWithRooms> sameClass = classes.stream().filter(item -> matchesClass(item.schoolClass(), key)).toList();
		if (sameClass.size() > 1) {
			return new Resolution(null, Code.AMBIGUOUS_CLASS);
		}
		if (sameClass.size() == 1) {
			List<Classroom> classrooms = sameClass.getFirst().classrooms();
			return switch (classrooms.size()) {
				case 0 -> new Resolution(null, Code.CLASS_WITHOUT_CLASSROOM);
				case 1 -> new Resolution(classrooms.getFirst(), null);
				default -> new Resolution(null, Code.CLASSROOM_REQUIRED);
			};
		}
		for (ClassWithRooms item : classes) {
			rooms.addAll(matching(item, room -> ImportText.normalize(room.code()).equals(key)));
		}
		return rooms.isEmpty() ? new Resolution(null, Code.UNKNOWN_CLASS) : unique(rooms);
	}

	private static Resolution unique(List<Classroom> rooms) {
		return rooms.size() == 1 ? new Resolution(rooms.getFirst(), null) : new Resolution(null, Code.AMBIGUOUS_CLASS);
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

	private static List<String> classLabels(SchoolClass schoolClass) {
		return schoolClass.series() == null ? List.of(schoolClass.code(), schoolClass.name())
			: List.of(schoolClass.code(), schoolClass.name(), schoolClass.name() + " " + schoolClass.series());
	}
}
