package com.galactique.gestionecole.employees.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.galactique.gestionecole.shared.ResultPage;

public interface EmployeeRepository {
	Employee save(String employeeNumber, String firstName, String lastName, String email,
		UUID positionId, Set<String> directRoleCodes);

	/** Prochain matricule libre de l'établissement. */
	String nextEmployeeNumber(UUID establishmentId);

	/** Recherche dans le nom, l'e-mail et le matricule, triée par nom ; null pour ne pas filtrer. */
	ResultPage<Employee> search(UUID establishmentId, String search, int page, int size);

	/** L'e-mail est unique au sein d'un établissement, pas entre établissements. */
	boolean existsByEstablishmentIdAndEmailAndIdNot(UUID establishmentId, String email, UUID employeeId);

	/** Fiches actives, tous établissements confondus, invitées à cette adresse et encore sans compte. */
	List<Employee> findAllPendingByEmail(String email);

	Optional<Employee> findById(UUID id);

	Optional<Employee> findByEmail(String email);

	Optional<Employee> findByEmailAndEstablishmentId(String email, UUID establishmentId);

	Optional<Employee> findByUserAccountIdAndEstablishmentId(UUID userAccountId, UUID establishmentId);

	List<Employee> findAllByUserAccountId(UUID userAccountId);

	Optional<Employee> findByIdForUpdate(UUID id);

	List<Employee> findAll();

	List<Employee> findAllByEstablishmentId(UUID establishmentId);

	List<Employee> findAllByPositionId(UUID positionId);

	Employee attachUserAccount(UUID employeeId, UUID userAccountId);

	Employee updateProfile(UUID employeeId, String firstName, String lastName,
		String email, UUID positionId);

	Employee updateRoles(UUID employeeId, Set<String> directRoleCodes);

	Employee disable(UUID employeeId);

	/** Désactivation due à la fermeture de l'établissement ; {@link #disable} et {@link #enable} effacent ce marqueur. */
	Employee disableByClosure(UUID employeeId);

	void clearClosureMarker(UUID employeeId);

	List<Employee> findAllDisabledByClosure(UUID establishmentId);

	Employee enable(UUID employeeId);

	/** Rôles que le compte tient de ses autres emplois actifs, quel que soit l'établissement. */
	default Set<String> findOtherActiveRoleCodes(UUID userAccountId, UUID excludedEmployeeId) {
		return findAllByUserAccountId(userAccountId).stream()
			.filter(employee -> employee.enabled() && !employee.id().equals(excludedEmployeeId))
			.flatMap(employee -> employee.roleCodes().stream())
			.collect(java.util.stream.Collectors.toUnmodifiableSet());
	}
}
