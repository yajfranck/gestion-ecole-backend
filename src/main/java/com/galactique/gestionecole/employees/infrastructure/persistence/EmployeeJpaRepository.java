package com.galactique.gestionecole.employees.infrastructure.persistence;

import com.galactique.gestionecole.shared.ResultPage;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface EmployeeJpaRepository extends JpaRepository<EmployeeEntity, UUID> {
	@Override
	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	List<EmployeeEntity> findAll();

	@Override
	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	Optional<EmployeeEntity> findById(UUID id);

	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	Optional<EmployeeEntity> findByEmailIgnoreCase(String email);

	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	Optional<EmployeeEntity> findByEmailIgnoreCaseAndEstablishmentId(String email, UUID establishmentId);

	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	Optional<EmployeeEntity> findByUserAccountIdAndEstablishmentId(UUID userAccountId, UUID establishmentId);

	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	List<EmployeeEntity> findAllByUserAccountId(UUID userAccountId);

	boolean existsByEstablishmentIdAndEmployeeNumber(UUID establishmentId, String employeeNumber);

	@Query(value = "select nextval('employee_number_sequence')", nativeQuery = true)
	long nextEmployeeNumber();

	@Query("""
		select e.id from EmployeeEntity e where e.establishmentId = :school
		and (""" + ResultPage.JPQL_FOLD + "concat(e.firstName, ' ', e.lastName)" + ResultPage.JPQL_UNFOLD + """
			 like :pattern escape '!'
			or """ + ResultPage.JPQL_FOLD + "concat(e.lastName, ' ', e.firstName)" + ResultPage.JPQL_UNFOLD + """
			 like :pattern escape '!'
			or lower(e.email) like :pattern escape '!' or lower(e.employeeNumber) like :pattern escape '!')
		order by e.lastName, e.firstName, e.employeeNumber, e.id
		""")
	org.springframework.data.domain.Page<UUID> searchIds(@Param("school") UUID school, @Param("pattern") String pattern,
		org.springframework.data.domain.Pageable pageable);

	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	List<EmployeeEntity> findAllByIdIn(List<UUID> ids);

	boolean existsByEstablishmentIdAndEmailIgnoreCaseAndIdNot(UUID establishmentId, String email, UUID id);

	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	List<EmployeeEntity> findAllByEmailIgnoreCaseAndUserAccountIdIsNullAndEnabledTrue(String email);

	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	List<EmployeeEntity> findAllByEstablishmentId(UUID establishmentId);

	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	List<EmployeeEntity> findAllByEstablishmentIdAndDisabledByClosureTrueOrderById(UUID establishmentId);

	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	List<EmployeeEntity> findAllByPosition_Id(UUID positionId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@EntityGraph(attributePaths = {"position", "position.roleCodes", "directRoleCodes"})
	@Query("select employee from EmployeeEntity employee where employee.id = :id")
	Optional<EmployeeEntity> findByIdForUpdate(@Param("id") UUID id);
}
