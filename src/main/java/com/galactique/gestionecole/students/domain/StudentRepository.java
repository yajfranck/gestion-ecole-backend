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

	Student save(UUID establishmentId, String firstName, String lastName, java.time.LocalDate dateOfBirth,
		String healthNotes, StudentCivilStatus civilStatus);
	Student updateProfile(UUID studentId, UUID establishmentId, String firstName, String lastName,
		java.time.LocalDate dateOfBirth, String healthNotes, StudentCivilStatus civilStatus);

	/** Fiche de l'école, même archivée, qui porte ce matricule national normalisé. */
	Optional<UUID> findIdByNationalStudentNumber(UUID establishmentId, String nationalStudentNumber);

	List<Student> findAllByEstablishmentId(UUID establishmentId);

	StudentPage findPageByEstablishmentId(UUID establishmentId, int page, int size);

	/** Recherche dans le nom complet (deux ordres) et le numéro, sans tenir compte de la casse. */
	StudentPage searchByEstablishmentId(UUID establishmentId, String search, int page, int size);

	List<Student> findActiveByEstablishmentIdAndIds(UUID establishmentId, List<UUID> studentIds);

	Optional<Student> findByIdAndEstablishmentId(UUID studentId, UUID establishmentId);

	Optional<Student> findIncludingArchivedByIdAndEstablishmentId(UUID studentId, UUID establishmentId);

	Student updateProfile(UUID studentId, UUID establishmentId, String firstName, String lastName);

	Student archive(UUID studentId, UUID establishmentId);

	/** Fiches ayant exactement ce statut, archives comprises ; {@code search} nul désactive la recherche. */
	StudentPage findPageByStatus(UUID establishmentId, StudentStatus status, String search, int page, int size);

	/** Verrouille la fiche, même archivée, et la relit en base. */
	Optional<Student> findForUpdate(UUID studentId, UUID establishmentId);

	Student updateStatus(UUID studentId, UUID establishmentId, StudentStatus status);

	/** Inscription active, quelle que soit l'année. */
	boolean hasActiveEnrollment(UUID studentId, UUID establishmentId);

	/** Inscription active dans une année active qui n'est pas terminée à la date donnée. */
	boolean isEnrolledInOpenYear(UUID studentId, UUID establishmentId, java.time.LocalDate today);
}
