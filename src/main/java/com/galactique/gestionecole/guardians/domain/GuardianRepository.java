package com.galactique.gestionecole.guardians.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.galactique.gestionecole.students.domain.Student;

public interface GuardianRepository {
	Optional<Guardian> findByEmail(String email);
	/** Avec le téléphone du compte, et non celui connu d'une école. */
	Optional<Guardian> findByUserAccountId(UUID userAccountId);
	Optional<Guardian> findByIdForUpdate(UUID guardianId);
	Guardian save(String firstName, String lastName, String email);
	Guardian save(String firstName, String lastName, String email, String phone);
	Guardian updateIdentity(UUID guardianId, String firstName, String lastName, String email);
	boolean hasStudentOutside(UUID guardianId, UUID establishmentId);
	boolean existsLink(UUID guardianId, UUID studentId);
	Optional<Student> findLinkedChild(UUID guardianId, UUID studentId);
	void link(UUID guardianId, UUID studentId);
    void updateLink(UUID guardianId,UUID studentId,String phone,String postalAddress,GuardianRelationship relationship);
	void unlink(UUID guardianId, UUID studentId);
	List<Guardian> findAllByStudentId(UUID studentId);
	List<Student> findChildren(UUID guardianId);
	Guardian attachUserAccount(UUID guardianId, UUID userAccountId);
}
