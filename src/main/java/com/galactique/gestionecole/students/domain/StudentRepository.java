package com.galactique.gestionecole.students.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StudentRepository {
    Student save(UUID establishmentId,String firstName,String lastName,java.time.LocalDate dateOfBirth,String healthNotes);
    Student updateProfile(UUID studentId,UUID establishmentId,String firstName,String lastName,java.time.LocalDate dateOfBirth,String healthNotes);
	Student save(UUID establishmentId, String firstName, String lastName);
	Student save(UUID establishmentId, String firstName, String lastName, java.time.LocalDate dateOfBirth);
	Student updateProfile(UUID studentId, UUID establishmentId, String firstName, String lastName, java.time.LocalDate dateOfBirth);

	List<Student> findAllByEstablishmentId(UUID establishmentId);

	StudentPage findPageByEstablishmentId(UUID establishmentId, int page, int size);

	/** Recherche dans le nom complet (deux ordres) et le numéro, sans tenir compte de la casse. */
	StudentPage searchByEstablishmentId(UUID establishmentId, String search, int page, int size);

	List<Student> findActiveByEstablishmentIdAndIds(UUID establishmentId, List<UUID> studentIds);

	Optional<Student> findByIdAndEstablishmentId(UUID studentId, UUID establishmentId);

	Optional<Student> findIncludingArchivedByIdAndEstablishmentId(UUID studentId, UUID establishmentId);

	Student updateProfile(UUID studentId, UUID establishmentId, String firstName, String lastName);

	Student archive(UUID studentId, UUID establishmentId);
}
