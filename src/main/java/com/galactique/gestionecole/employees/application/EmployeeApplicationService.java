package com.galactique.gestionecole.employees.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.shared.ResultPage;
import com.galactique.gestionecole.employees.domain.Employee;
import com.galactique.gestionecole.employees.domain.EmployeeInvitation;
import com.galactique.gestionecole.employees.domain.EmployeeInvitationRepository;
import com.galactique.gestionecole.employees.domain.EmployeeRepository;
import com.galactique.gestionecole.establishments.application.EstablishmentEmployeeDeactivation;
import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.positions.domain.Position;
import com.galactique.gestionecole.positions.domain.PositionRepository;
import com.galactique.gestionecole.security.application.CallerScopeService;
import com.galactique.gestionecole.security.application.PermissionDelegationPolicy;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.security.domain.UserAccountRepository;
import com.galactique.gestionecole.shared.mail.AfterCommitMail;
import com.galactique.gestionecole.subscriptions.application.SubscriptionQuotaService;

@Service
public class EmployeeApplicationService implements EstablishmentEmployeeDeactivation {
	private final CallerScopeService callerScope;
	private final UserAccountRepository accounts;
	private static final SecureRandom SECURE_RANDOM = new SecureRandom();
	private static final int INVITATION_TOKEN_BYTES = 32;
	private static final int INVITATION_TTL_HOURS = 48;

	private final EstablishmentRepository establishmentRepository;
	private final PositionRepository positionRepository;
	private final EmployeeRepository employeeRepository;
	private final EmployeeInvitationRepository invitationRepository;
	private final EmployeeInvitationMailer invitationMailer;
	private final SecurityAccountProvisioner securityAccountProvisioner;
	private final SubscriptionQuotaService subscriptionQuotas;
	private final AfterCommitMail mail;
	private final PermissionDelegationPolicy delegation;

	public EmployeeApplicationService(
		EstablishmentRepository establishmentRepository,
		PositionRepository positionRepository,
		EmployeeRepository employeeRepository,
		EmployeeInvitationRepository invitationRepository,
		EmployeeInvitationMailer invitationMailer,
		SecurityAccountProvisioner securityAccountProvisioner, CallerScopeService callerScope, UserAccountRepository accounts,
		SubscriptionQuotaService subscriptionQuotas, AfterCommitMail mail, PermissionDelegationPolicy delegation) {
		this.mail = mail;
		this.delegation = delegation;
		this.subscriptionQuotas = subscriptionQuotas;
		this.accounts = accounts;
		this.callerScope = callerScope;
		this.establishmentRepository = establishmentRepository;
		this.positionRepository = positionRepository;
		this.employeeRepository = employeeRepository;
		this.invitationRepository = invitationRepository;
		this.invitationMailer = invitationMailer;
		this.securityAccountProvisioner = securityAccountProvisioner;
	}

	/** Si l'e-mail échoue, la fiche reste enregistrée et l'invitation peut être renvoyée. */
	public Employee invite(CreateEmployeeCommand command, EmployeeActor actor) {
		return mail.execute(() -> create(command, actor));
	}

	private Employee create(CreateEmployeeCommand command, EmployeeActor actor) {
		Position position = positionRepository.findById(command.positionId())
			.filter(Position::enabled)
			.orElseThrow(EmployeeNotFoundException::new);
		if (actor.scopedEstablishmentId() != null && !actor.scopedEstablishmentId().equals(position.establishmentId())) {
			throw new EmployeeNotFoundException();
		}
		callerScope.requireEstablishment(actor.username(), position.establishmentId());
		var establishment = establishmentRepository.findById(position.establishmentId())
			.orElseThrow(EmployeeNotFoundException::new);
		if (!establishment.enabled()) {
			throw new EmployeeNotFoundException();
		}
		Set<String> directRoleCodes = validateDirectRoleCodes(command.directRoleCodes(), actor);
		Set<String> effectiveRoleCodes = effectiveRoleCodes(directRoleCodes, position.roleCodes());
		if (effectiveRoleCodes.isEmpty()) {
			throw new InvalidEmployeeRolesException();
		}
		delegation.requireAssignment(actor.username(), position.establishmentId(), effectiveRoleCodes);
		String email = command.email().strip().toLowerCase(Locale.ROOT);
		boolean duplicate = employeeRepository.findAllByEstablishmentId(position.establishmentId()).stream()
			.anyMatch(employee -> employee.email().equalsIgnoreCase(email));
		if (duplicate) {
			throw new EmployeeConflictException();
		}
		subscriptionQuotas.requireStaffCapacity(position.establishmentId(), 1);

		Employee employee;
		try {
			employee = employeeRepository.save(employeeRepository.nextEmployeeNumber(position.establishmentId()), command.firstName(), command.lastName(),
				email, position.id(), directRoleCodes);
		} catch (DataIntegrityViolationException exception) {
			throw new EmployeeConflictException();
		}
		return grantAccess(employee, effectiveRoleCodes);
	}

	/**
	 * Rattache la fiche au compte existant de cette adresse, sinon envoie une nouvelle invitation qui remplace
	 * les précédentes une fois partie. Un compte fermé par la fin d'un emploi est rouvert avec les seuls rôles en cours.
	 */
	private Employee grantAccess(Employee employee, Set<String> effectiveRoleCodes) {
		var existingAccount = accounts.findByUsername(employee.email());
		if (existingAccount.isPresent()) {
			invitationRepository.revokePending(employee.id());
			UUID accountId = existingAccount.get().id();
			boolean alreadyLinked = employeeRepository.findAllByUserAccountId(accountId).stream()
				.anyMatch(other -> other.establishmentId().equals(employee.establishmentId())
					&& !other.id().equals(employee.id()));
			if (existingAccount.get().locked() || alreadyLinked) {
				throw new EmployeeConflictException();
			}
			Employee linked = employeeRepository.attachUserAccount(employee.id(), accountId);
			securityAccountProvisioner.restoreEmployeeAccess(accountId, effectiveRoleCodes,
				employeeRepository.findOtherActiveRoleCodes(accountId, employee.id()));
			return linked;
		}

		String invitationToken = generateToken();
		// Précision de la base : la date sert ensuite à reconnaître les liens plus anciens.
		Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
		var invitation = invitationRepository.save(new EmployeeInvitation(
			UUID.randomUUID(), employee.id(), hashToken(invitationToken), now,
			now.plus(INVITATION_TTL_HOURS, ChronoUnit.HOURS), null));
		String establishmentName = establishmentRepository.findById(employee.establishmentId())
			.orElseThrow(EmployeeNotFoundException::new).name();
		mail.send(() -> invitationMailer.sendInvitation(employee, invitationToken, establishmentName),
			() -> invitationRepository.revokePendingBefore(invitation), () -> invitationRepository.delete(invitation.id()));
		return employee;
	}

	/** Renvoie une invitation à un employé actif qui n'a pas encore de compte, par exemple après expiration. */
	public Employee resendInvitation(UUID id, EmployeeActor actor) {
		return mail.execute(() -> resend(id, actor));
	}

	private Employee resend(UUID id, EmployeeActor actor) {
		findWithinScope(id, actor);
		Employee current = employeeRepository.findByIdForUpdate(id).filter(Employee::enabled)
			.orElseThrow(EmployeeNotFoundException::new);
		requireEnabledEstablishment(current);
		if (current.userAccountId() != null) {
			throw new EmployeeConflictException("Employee already has an active access");
		}
		return grantAccess(current, currentRoleCodes(current));
	}

	/** Réactive une fiche : le compte existant est rouvert, sinon une nouvelle invitation est envoyée. */
	public Employee reactivateEmployee(UUID id, EmployeeActor actor) {
		return mail.execute(() -> reactivate(id, actor));
	}

	private Employee reactivate(UUID id, EmployeeActor actor) {
		findWithinScope(id, actor);
		Employee current = employeeRepository.findByIdForUpdate(id).orElseThrow(EmployeeNotFoundException::new);
		requireEnabledEstablishment(current);
		if (current.enabled()) {
			throw new EmployeeConflictException("Employee is already active");
		}
		Set<String> effectiveRoleCodes = currentRoleCodes(current);
		subscriptionQuotas.requireStaffCapacity(current.establishmentId(), 1);
		Employee enabled = employeeRepository.enable(id);
		if (enabled.userAccountId() == null) {
			return grantAccess(enabled, effectiveRoleCodes);
		}
		securityAccountProvisioner.restoreEmployeeAccess(enabled.userAccountId(), effectiveRoleCodes,
			employeeRepository.findOtherActiveRoleCodes(enabled.userAccountId(), id));
		return enabled;
	}

	private void requireEnabledEstablishment(Employee employee) {
		establishmentRepository.findById(employee.establishmentId()).filter(Establishment::enabled)
			.orElseThrow(EmployeeNotFoundException::new);
	}

	private Set<String> currentRoleCodes(Employee employee) {
		Position position = positionRepository.findByIdAndEstablishmentId(employee.positionId(), employee.establishmentId())
			.filter(Position::enabled)
			.orElseThrow(EmployeeNotFoundException::new);
		Set<String> roleCodes = effectiveRoleCodes(employee.directRoleCodes(), position.roleCodes());
		if (roleCodes.isEmpty()) {
			throw new InvalidEmployeeRolesException();
		}
		return roleCodes;
	}

	@Transactional
	public void acceptInvitation(String token, String rawPassword) {
		if (token == null || token.isBlank() || token.length() > 100
			|| rawPassword == null || rawPassword.isBlank()
			|| rawPassword.length() < 12
			|| rawPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
			throw new InvalidEmployeeInvitationException();
		}

		Instant now = Instant.now();
		EmployeeInvitation invitation = invitationRepository.findByTokenHashForUpdate(hashToken(token))
			.orElseThrow(InvalidEmployeeInvitationException::new);
		if (invitation.isAccepted() || !invitation.expiresAt().isAfter(now)) {
			throw new InvalidEmployeeInvitationException();
		}

		Employee employee = employeeRepository.findByIdForUpdate(invitation.employeeId())
			.orElseThrow(InvalidEmployeeInvitationException::new);
		if (!employee.enabled() || employee.userAccountId() != null) {
			throw new InvalidEmployeeInvitationException();
		}
		Position position = positionRepository.findByIdAndEstablishmentId(
			employee.positionId(), employee.establishmentId())
			.filter(Position::enabled)
			.orElseThrow(InvalidEmployeeInvitationException::new);
		Set<String> effectiveRoleCodes = effectiveRoleCodes(employee.directRoleCodes(), position.roleCodes());
		if (effectiveRoleCodes.isEmpty()) {
			throw new InvalidEmployeeInvitationException();
		}

		// Déjà compté depuis son invitation : refusé seulement si la limite a été abaissée entre-temps.
		subscriptionQuotas.requireStaffCapacity(employee.establishmentId(), 0);
		UUID userAccountId = securityAccountProvisioner.createEmployeeAccount(
			employee.email(), rawPassword, effectiveRoleCodes);
		employeeRepository.attachUserAccount(employee.id(), userAccountId);
		invitationRepository.markAccepted(new EmployeeInvitation(
			invitation.id(), invitation.employeeId(), invitation.tokenHash(),
			invitation.createdAt(), invitation.expiresAt(), now));
		linkOtherPendingEmployments(employee, userAccountId);
	}

	/** L'adresse étant prouvée, les autres écoles qui l'ont invitée n'exigent pas une seconde acceptation. */
	private void linkOtherPendingEmployments(Employee accepted, UUID userAccountId) {
		for (Employee pending : employeeRepository.findAllPendingByEmail(accepted.email())) {
			if (!pending.roleCodes().isEmpty()) {
				invitationRepository.revokePending(pending.id());
				employeeRepository.attachUserAccount(pending.id(), userAccountId);
				securityAccountProvisioner.addEmployeeRoles(userAccountId, pending.roleCodes());
			}
		}
	}

	@Transactional(readOnly = true)
	public List<Employee> findAll(EmployeeActor actor) {
		return findEstablishments(actor).stream()
			.flatMap(establishment -> employeeRepository.findAllByEstablishmentId(establishment.id()).stream()).toList();
	}

	@Transactional(readOnly = true)
	public ResultPage<Employee> search(UUID establishmentId, String search, int page, int size, EmployeeActor actor) {
		if (!ResultPage.accepts(page, size, search)) {
			throw new IllegalArgumentException("Invalid page, size or search");
		}
		// Même périmètre que la liste complète : une école inaccessible donne un résultat vide.
		if (findEstablishments(actor).stream().noneMatch(establishment -> establishment.id().equals(establishmentId))) {
			return new ResultPage<>(List.of(), page, size, 0);
		}
		return employeeRepository.search(establishmentId, search, page, size);
	}

	@Transactional(readOnly = true)
	public Employee findById(UUID id, EmployeeActor actor) {
		return findWithinScope(id, actor);
	}

	private Employee findWithinScope(UUID id, EmployeeActor actor) {
		Employee employee = employeeRepository.findById(id).orElseThrow(EmployeeNotFoundException::new);
		if (actor.scopedEstablishmentId() != null && !actor.scopedEstablishmentId().equals(employee.establishmentId())) {
			throw new EmployeeNotFoundException();
		}
		callerScope.requireEstablishment(actor.username(), employee.establishmentId());
		return employee;
	}

	public Employee updateProfile(UUID id, UpdateEmployeeCommand command, EmployeeActor actor) {
		return mail.execute(() -> update(id, command, actor));
	}

	private Employee update(UUID id, UpdateEmployeeCommand command, EmployeeActor actor) {
		Employee current = findWithinScope(id, actor);
		if (!current.enabled()) {
			throw new EmployeeNotFoundException();
		}
		String firstName = command.firstName() == null ? current.firstName() : command.firstName();
		String lastName = command.lastName() == null ? current.lastName() : command.lastName();
		String email = command.email() == null ? current.email() : command.email().strip().toLowerCase(Locale.ROOT);
		UUID positionId = command.positionId() == null ? current.positionId() : command.positionId();
		Position position = positionRepository.findByIdAndEstablishmentId(positionId, current.establishmentId())
			.filter(Position::enabled)
			.orElseThrow(EmployeeNotFoundException::new);

		if (employeeRepository.existsByEstablishmentIdAndEmailAndIdNot(current.establishmentId(), email, id)) {
			throw new EmployeeConflictException();
		}
		boolean emailChanged = !current.email().equals(email);
		requireProfileDelegation(current, position, emailChanged, actor);
		// L'e-mail est l'identifiant de connexion : une école ne peut pas le changer pour les autres.
		if (emailChanged && current.userAccountId() != null
			&& employeeRepository.findAllByUserAccountId(current.userAccountId()).stream()
				.anyMatch(other -> other.enabled() && !other.id().equals(id))) {
			throw new EmployeeConflictException("Email is shared with an active employment in another establishment");
		}
		if (emailChanged && current.userAccountId() != null && servesBeyondEmployment(current.userAccountId())) {
			throw new EmployeeConflictException("Email is used by a guardian or platform account");
		}

		Employee updated = employeeRepository.updateProfile(id, firstName, lastName, email, positionId);
		Set<String> effectiveRoleCodes = effectiveRoleCodes(updated.directRoleCodes(), position.roleCodes());
		if (updated.userAccountId() == null) {
			// Le lien envoyé à l'ancienne adresse ne doit pas ouvrir un compte au nom de la nouvelle.
			if (!emailChanged) {
				return updated;
			}
			invitationRepository.revokePending(id);
			return grantAccess(updated, effectiveRoleCodes);
		}
		if (emailChanged || !current.positionId().equals(updated.positionId())) {
			securityAccountProvisioner.updateEmployeeAccount(updated.userAccountId(), updated.email(), effectiveRoleCodes,
				employeeRepository.findOtherActiveRoleCodes(updated.userAccountId(), id));
		}
		return updated;
	}

	/**
	 * Changer de poste donne des droits ; changer l'adresse d'un compte en donne le contrôle, puisqu'elle reçoit le lien
	 * de réinitialisation du mot de passe.
	 */
	private void requireProfileDelegation(Employee current, Position position, boolean emailChanged, EmployeeActor actor) {
		boolean self = current.userAccountId() != null
			&& current.userAccountId().equals(callerScope.requireAccount(actor.username()).id());
		if (!position.id().equals(current.positionId())) {
			if (self) {
				delegation.requireRoles(actor.username(), current.establishmentId(), position.roleCodes());
			} else {
				delegation.requireAssignment(actor.username(), current.establishmentId(), position.roleCodes());
			}
		}
		if (emailChanged && !self) {
			if (current.userAccountId() != null) {
				delegation.requireRoles(actor.username(), current.establishmentId(), current.roleCodes());
			} else {
				delegation.requireAssignment(actor.username(), current.establishmentId(), current.roleCodes());
			}
		}
	}

	/** Portail tuteur ou périmètre plateforme : l'identifiant n'appartient pas à l'école qui emploie la personne. */
	private boolean servesBeyondEmployment(UUID userAccountId) {
		return accounts.findById(userAccountId).orElseThrow().roles().stream()
			.anyMatch(role -> "PARENT".equals(role.code()) || callerScope.isPlatformRole(role.code()));
	}

	@Transactional
	public Employee updateRoles(UUID id, List<String> roleCodes, EmployeeActor actor) {
		Employee current = findWithinScope(id, actor);
		if (!current.enabled()) {
			throw new EmployeeNotFoundException();
		}
		Set<String> requestedRoles = validateDirectRoleCodes(roleCodes == null ? Set.of() : Set.copyOf(roleCodes), actor);
		Position position = positionRepository.findByIdAndEstablishmentId(current.positionId(), current.establishmentId())
			.filter(Position::enabled)
			.orElseThrow(EmployeeNotFoundException::new);
		Set<String> effectiveRoleCodes = effectiveRoleCodes(requestedRoles, position.roleCodes());
		if (effectiveRoleCodes.isEmpty()) {
			throw new InvalidEmployeeRolesException();
		}
		Set<String> added = new java.util.LinkedHashSet<>(requestedRoles);
		added.removeAll(current.roleCodes());
		delegation.requireAssignment(actor.username(), current.establishmentId(), added);
		Employee updated = employeeRepository.updateRoles(id, requestedRoles);
		if (updated.userAccountId() != null) {
			securityAccountProvisioner.updateEmployeeRoles(updated.userAccountId(), effectiveRoleCodes,
				employeeRepository.findOtherActiveRoleCodes(updated.userAccountId(), id));
		}
		return updated;
	}

	@Transactional
	public void deactivateEmployee(UUID id, EmployeeActor actor) {
		Employee current = findWithinScope(id, actor);
		if (current.enabled()) {
			employeeRepository.disable(id);
			revokeAccess(current);
		} else {
			// Une désactivation individuelle l'emporte sur celle due à la fermeture de l'établissement.
			employeeRepository.clearClosureMarker(id);
		}
	}

	@Override
	@Transactional
	public void disableEmployeeForEstablishment(UUID establishmentId) {
		employeeRepository.findAllByEstablishmentId(establishmentId).stream()
			.filter(Employee::enabled).forEach(employee -> {
				employeeRepository.disableByClosure(employee.id());
				revokeAccess(employee);
			});
	}

	/** Un employé dont le poste ou les rôles ne sont plus utilisables reste inactif et se réactive individuellement. */
	@Override
	@Transactional
	public EmployeeReactivation reactivateEmployeesForEstablishment(UUID establishmentId) {
		List<Employee> closed = employeeRepository.findAllDisabledByClosure(establishmentId);
		Map<UUID, Set<String>> rolesByEmployee = new HashMap<>();
		for (Employee employee : closed) {
			rolesByEmployee.put(employee.id(), positionRepository
				.findByIdAndEstablishmentId(employee.positionId(), establishmentId).filter(Position::enabled)
				.map(position -> effectiveRoleCodes(employee.directRoleCodes(), position.roleCodes())).orElse(Set.of()));
		}
		// Tout ou rien : l'établissement reste fermé si son abonnement ne couvre pas tout le personnel à rouvrir.
		int toReactivate = (int) rolesByEmployee.values().stream().filter(roles -> !roles.isEmpty()).count();
		if (toReactivate > 0) {
			subscriptionQuotas.requireStaffCapacity(establishmentId, toReactivate);
		}
		int reactivated = 0;
		int skipped = 0;
		for (Employee employee : closed) {
			Set<String> roleCodes = rolesByEmployee.get(employee.id());
			if (roleCodes.isEmpty()) {
				employeeRepository.clearClosureMarker(employee.id());
				skipped++;
				continue;
			}
			employeeRepository.enable(employee.id());
			// Sans compte, l'invitation déjà envoyée reste valable ; elle peut être renvoyée si elle a expiré.
			if (employee.userAccountId() != null) {
				securityAccountProvisioner.restoreEmployeeAccess(employee.userAccountId(), roleCodes,
					employeeRepository.findOtherActiveRoleCodes(employee.userAccountId(), employee.id()));
			}
			reactivated++;
		}
		return new EmployeeReactivation(reactivated, skipped);
	}

	private void revokeAccess(Employee employee) {
		if (employee.userAccountId() != null) {
			securityAccountProvisioner.revokeEmployeeAccess(employee.userAccountId(),
				employeeRepository.findOtherActiveRoleCodes(employee.userAccountId(), employee.id()));
		}
	}

	@Transactional(readOnly = true)
	public Employee findCurrent(String username, UUID establishmentId) {
		return callerScope.requireMember(username, establishmentId);
	}

	@Transactional(readOnly = true)
	public List<Establishment> findEstablishments(EmployeeActor actor) {
		if (actor.scopedEstablishmentId() != null) {
			callerScope.requireEstablishment(actor.username(), actor.scopedEstablishmentId());
			return establishmentRepository.findById(actor.scopedEstablishmentId())
				.filter(Establishment::enabled).stream().toList();
		}
		return callerScope.findStaffEstablishments(actor.username());
	}

	private Set<String> validateDirectRoleCodes(Set<String> roleCodes, EmployeeActor actor) {
		Set<String> normalized = roleCodes == null ? Set.of() : Set.copyOf(roleCodes);
		if (!Set.of("STAFF", "ESTABLISHMENT_ADMIN").containsAll(normalized)) {
			throw new InvalidEmployeeRolesException();
		}
		return normalized;
	}

	private Set<String> effectiveRoleCodes(Set<String> directRoleCodes, Set<String> positionRoleCodes) {
		Set<String> effectiveRoleCodes = new java.util.LinkedHashSet<>(directRoleCodes);
		effectiveRoleCodes.addAll(positionRoleCodes);
		return Set.copyOf(effectiveRoleCodes);
	}

	private String generateToken() {
		byte[] token = new byte[INVITATION_TOKEN_BYTES];
		SECURE_RANDOM.nextBytes(token);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(token);
	}

	private String hashToken(String token) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
				.digest(token.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
