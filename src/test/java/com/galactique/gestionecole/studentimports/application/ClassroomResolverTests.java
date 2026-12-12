package com.galactique.gestionecole.studentimports.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.galactique.gestionecole.schoolclasses.domain.Classroom;
import com.galactique.gestionecole.schoolclasses.domain.SchoolClass;
import com.galactique.gestionecole.studentimports.application.ClassroomResolver.ClassWithRooms;
import com.galactique.gestionecole.studentimports.domain.StudentImportError.Code;

class ClassroomResolverTests {
	private static final UUID SCHOOL = UUID.randomUUID();
	private final ClassWithRooms sixth = schoolClass("6EME", "Sixième", null, "A", "B");
	private final ClassWithRooms fifth = schoolClass("5EME", "Cinquième", null);
	private final ClassWithRooms firstC = schoolClass("1ERE-C", "Première", "C");
	private final ClassroomResolver resolver = new ClassroomResolver(List.of(sixth, fifth, firstC));

	@Test
	void findsAnExistingRoom() {
		var resolution = resolver.resolve("sixieme b");
		assertEquals(sixth.schoolClass().id(), resolution.schoolClassId());
		assertEquals("B", resolution.classroom().code());
	}

	@ParameterizedTest
	@ValueSource(strings = {"Sixième", "6eme", "Sixième C", "6EME C2"})
	void keepsTheClassWhenTheRoomIsMissingOrNotSpecified(String label) {
		assertWithoutRoom(sixth, label);
	}

	@Test
	void acceptsAClassWithoutAnyRoom() {
		assertWithoutRoom(fifth, "Cinquième");
		assertWithoutRoom(fifth, "Cinquième A");
		assertWithoutRoom(firstC, "Première C 1");
	}

	@ParameterizedTest
	@ValueSource(strings = {"Terminale", "Première D", "Sixième bilingue", "Sixième A B"})
	void neverGuessesAnotherClass(String label) {
		assertEquals(Code.UNKNOWN_CLASS, resolver.resolve(label).error());
	}

	@Test
	void refusesAnAmbiguousClass() {
		var ambiguous = new ClassroomResolver(List.of(firstC, schoolClass("1ERE-D", "Première", "D")));
		assertEquals(Code.AMBIGUOUS_CLASS, ambiguous.resolve("Première").error());
	}

	private void assertWithoutRoom(ClassWithRooms expected, String label) {
		var resolution = resolver.resolve(label);
		assertNull(resolution.error());
		assertEquals(expected.schoolClass().id(), resolution.schoolClassId());
		assertNull(resolution.classroom());
	}

	private static ClassWithRooms schoolClass(String code, String name, String series, String... rooms) {
		Instant now = Instant.EPOCH;
		var schoolClass = new SchoolClass(UUID.randomUUID(), SCHOOL, code, name, series, true, now, now);
		return new ClassWithRooms(schoolClass, Arrays.stream(rooms).map(room -> new Classroom(UUID.randomUUID(), SCHOOL,
			UUID.randomUUID(), schoolClass.id(), room, "Salle " + room, 40, true, now, now)).toList());
	}
}
