package com.galactique.gestionecole.establishments.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class EstablishmentTests {
	@Test
	void exposesCyclesInDeclarationOrderWhateverTheInsertionOrder() {
		Instant now = Instant.now();

		Establishment establishment = new Establishment(UUID.randomUUID(), "SCH-1", "School", null,
			Set.of(EstablishmentType.LYCEE, EstablishmentType.MATERNELLE, EstablishmentType.COLLEGE),
			true, now, now);

		assertEquals(List.of(EstablishmentType.MATERNELLE, EstablishmentType.COLLEGE, EstablishmentType.LYCEE),
			List.copyOf(establishment.types()));
	}

	@Test
	void keepsCyclesIndependentFromTheCallerCollection() {
		Instant now = Instant.now();
		Set<EstablishmentType> mutable = EnumSet.of(EstablishmentType.PRIMAIRE);

		Establishment establishment = new Establishment(UUID.randomUUID(), "SCH-2", "School", null, mutable,
			true, now, now);
		mutable.add(EstablishmentType.LYCEE);

		assertEquals(Set.of(EstablishmentType.PRIMAIRE), establishment.types());
		assertThrows(UnsupportedOperationException.class,
			() -> establishment.types().add(EstablishmentType.LYCEE));
	}

	@Test
	void derivesTheSubsystemFromTheDeclaredCycles() {
		Instant now = Instant.now();

		Establishment francophone = new Establishment(UUID.randomUUID(), "SCH-FR", "School", null,
			Set.of(EstablishmentType.COLLEGE, EstablishmentType.LYCEE), true, now, now);
		Establishment bilingue = new Establishment(UUID.randomUUID(), "SCH-BI", "School", null,
			Set.of(EstablishmentType.COLLEGE, EstablishmentType.SECONDARY), true, now, now);
		Establishment anglophone = new Establishment(UUID.randomUUID(), "SCH-EN", "School", null,
			Set.of(EstablishmentType.NURSERY, EstablishmentType.PRIMARY), true, now, now);

		assertEquals(Set.of(EducationSubsystem.FRANCOPHONE), francophone.subsystems());
		assertEquals(Set.of(EducationSubsystem.FRANCOPHONE, EducationSubsystem.ANGLOPHONE),
			bilingue.subsystems());
		assertEquals(Set.of(EducationSubsystem.ANGLOPHONE), anglophone.subsystems());
	}

	@Test
	void reportsNoSubsystemWhenNoCycleIsDeclared() {
		Instant now = Instant.now();

		Establishment establishment = new Establishment(UUID.randomUUID(), "SCH-4", "School", null, Set.of(),
			true, now, now);

		assertEquals(Set.of(), establishment.subsystems());
	}

	@Test
	void acceptsNoCycleForEstablishmentsCreatedBeforeCyclesExisted() {
		Instant now = Instant.now();

		Establishment establishment = new Establishment(UUID.randomUUID(), "SCH-3", "School", null, Set.of(),
			true, now, now);

		assertEquals(Set.of(), establishment.types());
	}
}
