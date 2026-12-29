package com.galactique.gestionecole.guardians.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.notifications.application.GuardianNotice;
import com.galactique.gestionecole.security.application.PhoneAccessService;
import com.galactique.gestionecole.shared.PhoneNumbers;
import com.galactique.gestionecole.employees.application.EmployeeAccessDeniedException;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.employees.application.EmployeeApplicationService;
import com.galactique.gestionecole.establishments.domain.Establishment;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.guardians.domain.Guardian;
import com.galactique.gestionecole.guardians.domain.GuardianInvitation;
import com.galactique.gestionecole.guardians.domain.GuardianInvitationRepository;
import com.galactique.gestionecole.guardians.domain.GuardianRelationship;
import com.galactique.gestionecole.guardians.domain.GuardianRepository;
import com.galactique.gestionecole.security.domain.SecurityAccountProvisioner;
import com.galactique.gestionecole.security.domain.UserAccountRepository;
import com.galactique.gestionecole.students.domain.Student;
import com.galactique.gestionecole.students.domain.StudentRepository;
import com.galactique.gestionecole.licenses.application.LicenseApplicationService;
import com.galactique.gestionecole.licenses.domain.LicenseFeature;
import com.galactique.gestionecole.shared.mail.AfterCommitMail;

@Service
public class GuardianApplicationService {
	private static final SecureRandom SECURE_RANDOM = new SecureRandom();
	private static final int INVITATION_TOKEN_BYTES = 32;
	private static final int INVITATION_TTL_HOURS = 48;
	public static final String INVITATION_PENDING = "INVITATION_PENDING";
	public static final String NO_PORTAL_ACCESS = "NO_PORTAL_ACCESS";

	private final GuardianRepository guardianRepository;
	private final GuardianInvitationRepository invitationRepository;
	private final StudentRepository studentRepository;
	private final EmployeeApplicationService employeeApplicationService;
	private final SecurityAccountProvisioner securityAccountProvisioner;
	private final UserAccountRepository userAccountRepository;
	private final GuardianInvitationMailer invitationMailer;
	private final LicenseApplicationService licenseApplicationService;
	private final AfterCommitMail mail;
	private final EstablishmentRepository establishmentRepository;
	private final PhoneAccessService phoneAccess;
	private final ApplicationEventPublisher events;

	public GuardianApplicationService(GuardianRepository guardianRepository,
		GuardianInvitationRepository invitationRepository, StudentRepository studentRepository,
		EmployeeApplicationService employeeApplicationService,
		SecurityAccountProvisioner securityAccountProvisioner, UserAccountRepository userAccountRepository,
		GuardianInvitationMailer invitationMailer, LicenseApplicationService licenseApplicationService,
		AfterCommitMail mail, EstablishmentRepository establishmentRepository, PhoneAccessService phoneAccess,
		ApplicationEventPublisher events) {
		this.phoneAccess = phoneAccess;
		this.events = events;
		this.establishmentRepository = establishmentRepository;
		this.mail = mail;
		this.guardianRepository = guardianRepository;
		this.invitationRepository = invitationRepository;
		this.studentRepository = studentRepository;
		this.employeeApplicationService = employeeApplicationService;
		this.securityAccountProvisioner = securityAccountProvisioner;
		this.userAccountRepository = userAccountRepository;
		this.invitationMailer = invitationMailer;
		this.licenseApplicationService = licenseApplicationService;
	}

	/** Si l'e-mail échoue, le tuteur reste rattaché et l'invitation peut être renvoyée. */
	public GuardianLinkResult linkToStudent(UUID establishmentId, UUID studentId,
		String firstName, String lastName, String email, EmployeeActor actor) {
		return mail.execute(() -> linkAndInvite(establishmentId, studentId, firstName, lastName, email, actor));
	}

	private GuardianLinkResult linkAndInvite(UUID establishmentId, UUID studentId,
		String firstName, String lastName, String email, EmployeeActor actor) {
		requireAccessibleStudent(establishmentId, studentId, actor);
		var result = link(studentId, firstName, lastName, email);
		if (INVITATION_PENDING.equals(result.status())) {
			invite(result.guardian(), establishmentId);
			return new GuardianLinkResult(result.guardian(), "INVITATION_SENT");
		}
		return result;
	}

	/**
	 * Rattache un tuteur importé sans envoyer d’e-mail : l’appelant crée et envoie l’invitation après validation
	 * de l’import. Sans e-mail, aucun rapprochement n’est tenté sur le nom, pour ne pas confondre des homonymes.
	 */
	@Transactional
	public GuardianLinkResult linkImported(UUID establishmentId, UUID studentId, String firstName, String lastName,
		String email, GuardianRelationship relationship, EmployeeActor actor) {
		requireAccessibleStudent(establishmentId, studentId, actor);
		GuardianLinkResult result;
		if (email == null) {
			Guardian guardian = guardianRepository.save(firstName.strip(), lastName.strip(), null);
			guardianRepository.link(guardian.id(), studentId);
			result = new GuardianLinkResult(guardian, NO_PORTAL_ACCESS);
		} else {
			result = link(studentId, firstName, lastName, email);
		}
		guardianRepository.updateLink(result.guardian().id(), studentId, null, null, relationship);
		return result;
	}

	/** Enregistre une invitation sans l’envoyer ; le jeton en clair n’existe que dans la valeur retournée. */
	@Transactional
	public PendingGuardianInvitation createInvitation(Guardian guardian, UUID establishmentId) {
		String token = generateToken();
		saveInvitation(guardian, token);
		return new PendingGuardianInvitation(guardian, token, establishmentName(establishmentId));
	}

	private String establishmentName(UUID establishmentId) {
		return establishmentRepository.findById(establishmentId).orElseThrow(GuardianNotFoundException::new).name();
	}

	private GuardianInvitation saveInvitation(Guardian guardian, String token) {
		// Précision de la base : la date sert ensuite à reconnaître les liens plus anciens.
		Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
		return invitationRepository.save(new GuardianInvitation(UUID.randomUUID(), guardian.id(), hashToken(token),
			now, now.plus(INVITATION_TTL_HOURS, ChronoUnit.HOURS), null));
	}

	/** Le nouveau lien ne remplace les précédents qu'une fois envoyé. */
	private void invite(Guardian guardian, UUID establishmentId) {
		String establishmentName = establishmentName(establishmentId);
		String token = generateToken();
		var invitation = saveInvitation(guardian, token);
		mail.send(() -> invitationMailer.sendInvitation(guardian, token, establishmentName),
			() -> invitationRepository.revokePendingBefore(invitation), () -> invitationRepository.delete(invitation.id()));
	}

	private GuardianLinkResult link(UUID studentId, String firstName, String lastName, String email) {
		String normalizedEmail = email.strip().toLowerCase(Locale.ROOT);
		var existingAccount = userAccountRepository.findByUsername(normalizedEmail);
		Guardian guardian = existingAccount.flatMap(account -> guardianRepository.findByUserAccountId(account.id()))
			.or(() -> guardianRepository.findByEmail(normalizedEmail)).orElseGet(() -> {
			try {
				return guardianRepository.save(firstName.strip(), lastName.strip(), normalizedEmail);
			} catch (DataIntegrityViolationException exception) {
				throw new GuardianConflictException();
			}
		});
		if (!guardian.enabled()) {
			throw new GuardianNotFoundException();
		}
		if (guardian.userAccountId() != null && existingAccount.isPresent()
			&& !guardian.userAccountId().equals(existingAccount.orElseThrow().id())) {
			throw new GuardianConflictException();
		}
		if (guardianRepository.existsLink(guardian.id(), studentId)) {
			throw new GuardianConflictException();
		}
		try {
			guardianRepository.link(guardian.id(), studentId);
		} catch (DataIntegrityViolationException exception) {
			throw new GuardianConflictException();
		}
		if (guardian.userAccountId() != null) {
			return new GuardianLinkResult(guardian, "ACCESS_ALREADY_ACTIVE");
		}
		if (existingAccount.isPresent()) {
			return attachAccount(guardian, existingAccount.orElseThrow().id());
		}
		return new GuardianLinkResult(guardian, INVITATION_PENDING);
	}

	private GuardianLinkResult attachAccount(Guardian guardian, UUID accountId) {
		securityAccountProvisioner.addGuardianRole(accountId);
		return new GuardianLinkResult(guardianRepository.attachUserAccount(guardian.id(), accountId), "ACCESS_ALREADY_ACTIVE");
	}

	/**
	 * Renvoie l’e-mail d’activation d’un tuteur sans compte, par exemple après expiration ; les liens précédents sont
	 * révoqués. Si un compte existe désormais à cette adresse, il est rattaché sans e-mail.
	 */
	public GuardianLinkResult resendInvitation(UUID establishmentId, UUID studentId, UUID guardianId, EmployeeActor actor) {
		return mail.execute(() -> resend(establishmentId, studentId, guardianId, actor));
	}

	private GuardianLinkResult resend(UUID establishmentId, UUID studentId, UUID guardianId, EmployeeActor actor) {
		requireAccessibleStudent(establishmentId, studentId, actor);
		Guardian linked = findLinkedGuardian(guardianId, studentId);
		if (linked.userAccountId() == null && linked.email() != null
			&& userAccountRepository.findByUsername(linked.email()).isPresent()) {
			// Même ordre de verrouillage que l’acceptation : l’invitation avant le tuteur.
			invitationRepository.revokePending(guardianId);
		}
		Guardian guardian = guardianRepository.findByIdForUpdate(guardianId).filter(Guardian::enabled)
			.orElseThrow(GuardianNotFoundException::new);
		if (guardian.userAccountId() != null) {
			throw new GuardianIdentityConflictException(GuardianIdentityConflictException.Reason.GUARDIAN_ACCESS_ACTIVE);
		}
		if (guardian.email() == null) {
			throw new GuardianIdentityConflictException(GuardianIdentityConflictException.Reason.GUARDIAN_EMAIL_MISSING);
		}
		var account = userAccountRepository.findByUsername(guardian.email());
		if (account.isPresent()) {
			if (guardianRepository.findByUserAccountId(account.get().id()).isPresent()) {
				throw new GuardianIdentityConflictException(GuardianIdentityConflictException.Reason.GUARDIAN_EMAIL_IN_USE);
			}
			var attached = attachAccount(guardian, account.get().id());
			return new GuardianLinkResult(withLinkContact(attached.guardian(), linked), attached.status());
		}
		invite(guardian, establishmentId);
		return new GuardianLinkResult(withLinkContact(guardian, linked), "INVITATION_SENT");
	}

	private static Guardian withLinkContact(Guardian guardian, Guardian linked) {
		return guardian.withContact(linked.phone(), linked.postalAddress(), linked.relationship());
	}

    public GuardianLinkResult linkToStudent(UUID school,UUID student,String firstName,String lastName,String email,
        String phone,String postalAddress,com.galactique.gestionecole.guardians.domain.GuardianRelationship relationship,EmployeeActor actor) {
        return mail.execute(() -> linkWithContact(school,student,firstName,lastName,email,phone,postalAddress,relationship,actor));
    }
    private GuardianLinkResult linkWithContact(UUID school,UUID student,String firstName,String lastName,String email,
        String phone,String postalAddress,com.galactique.gestionecole.guardians.domain.GuardianRelationship relationship,EmployeeActor actor) {
        var result=email==null || email.isBlank()?linkByPhone(school,student,firstName,lastName,phone,actor):linkToStudent(school,student,firstName,lastName,email,actor);
        guardianRepository.updateLink(result.guardian().id(),student,contact(phone,40),contact(postalAddress,254),relationship);
        return new GuardianLinkResult(result.guardian().withContact(contact(phone,40),contact(postalAddress,254),relationship),result.status());
    }
	/** Sans e-mail : un numéro qui ouvre déjà un compte désigne le même parent, sinon une fiche sans accès est créée. */
	private GuardianLinkResult linkByPhone(UUID establishmentId, UUID studentId, String firstName, String lastName, String phone, EmployeeActor actor) {
		requireAccessibleStudent(establishmentId, studentId, actor);
		var known = PhoneNumbers.mobile(phone).flatMap(phoneAccess::findAccount).flatMap(guardianRepository::findByUserAccountId);
		Guardian guardian = known.orElseGet(() -> guardianRepository.save(firstName.strip(), lastName.strip(), null));
		if (!guardian.enabled()) {
			throw new GuardianNotFoundException();
		}
		if (guardianRepository.existsLink(guardian.id(), studentId)) {
			throw new GuardianConflictException();
		}
		guardianRepository.link(guardian.id(), studentId);
		return new GuardianLinkResult(guardian, known.isPresent() ? "ACCESS_ALREADY_ACTIVE" : NO_PORTAL_ACCESS);
	}

	/**
	 * Ouvre un compte parent avec le numéro connu de l'école, ou remplace ce numéro si le compte n'a pas d'e-mail.
	 * Refusé pour un parent partagé avec une autre école : changer son numéro donnerait accès aux enfants de celle-ci.
	 */
	@Transactional
	public Guardian openPhoneAccess(UUID establishmentId, UUID studentId, UUID guardianId, EmployeeActor actor) {
		requireAccessibleStudent(establishmentId, studentId, actor);
		phoneAccess.requireAvailable();
		Guardian linked = findLinkedGuardian(guardianId, studentId);
		Guardian guardian = guardianRepository.findByIdForUpdate(guardianId).filter(Guardian::enabled).orElseThrow(GuardianNotFoundException::new);
		String phone = PhoneNumbers.mobile(linked.phone()).orElseThrow(() ->
			new GuardianIdentityConflictException(GuardianIdentityConflictException.Reason.GUARDIAN_PHONE_MISSING));
		if (guardianRepository.hasStudentOutside(guardianId, establishmentId)) {
			throw new GuardianIdentityConflictException(GuardianIdentityConflictException.Reason.GUARDIAN_SHARED);
		}
		UUID account = guardian.userAccountId();
		if (account == null) {
			account = securityAccountProvisioner.createGuardianAccount(PhoneAccessService.PHONE_ONLY_PREFIX + guardianId, generateToken());
			guardianRepository.attachUserAccount(guardianId, account);
			invitationRepository.revokePending(guardianId);
		} else if (userAccountRepository.findById(account).filter(PhoneAccessService::passwordless).isEmpty()) {
			throw new GuardianIdentityConflictException(GuardianIdentityConflictException.Reason.GUARDIAN_ACCESS_ACTIVE);
		}
		phoneAccess.grant(account, phone);
		events.publishEvent(new GuardianNotice(establishmentId, studentId, GuardianNotice.Kind.PHONE_ACCESS,
			establishmentName(establishmentId) + " : votre acces parent est ouvert. Connectez-vous avec ce numero dans l'application Gestion Ecole.",
			guardianId + ":" + phone, guardianId));
		return findLinkedGuardian(guardianId, studentId);
	}

    @Transactional
    public Guardian updateContact(UUID school,UUID student,UUID guardian,String phone,String postalAddress,
        com.galactique.gestionecole.guardians.domain.GuardianRelationship relationship,EmployeeActor actor) {
        requireAccessibleStudent(school,student,actor);
        if(!guardianRepository.existsLink(guardian,student)) { throw new GuardianNotFoundException(); }
        guardianRepository.updateLink(guardian,student,contact(phone,40),contact(postalAddress,254),relationship);
        return guardianRepository.findAllByStudentId(student).stream().filter(g->g.id().equals(guardian)).findFirst().orElseThrow(GuardianNotFoundException::new);
    }

	/**
	 * Modifie l’identité du tuteur, commune à tous ses enfants, et ses coordonnées propres à cet élève.
	 * Un nouvel e-mail révoque les invitations précédentes et en envoie une à la nouvelle adresse.
	 */
	public Guardian update(UUID establishmentId, UUID studentId, UUID guardianId, UpdateGuardianCommand command,
		EmployeeActor actor) {
		return mail.execute(() -> updateLinked(establishmentId, studentId, guardianId, command, actor));
	}

	private Guardian updateLinked(UUID establishmentId, UUID studentId, UUID guardianId, UpdateGuardianCommand command,
		EmployeeActor actor) {
		requireAccessibleStudent(establishmentId, studentId, actor);
		if (!guardianRepository.existsLink(guardianId, studentId)) {
			throw new GuardianNotFoundException();
		}
		String requestedEmail = command.email() == null ? null : command.email().strip().toLowerCase(Locale.ROOT);
		if (requestedEmail != null) {
			// Même ordre de verrouillage que l’acceptation : l’invitation avant le tuteur.
			invitationRepository.revokePendingIfEmailChanges(guardianId, requestedEmail);
		}
		Guardian current = guardianRepository.findByIdForUpdate(guardianId).filter(Guardian::enabled)
			.orElseThrow(GuardianNotFoundException::new);
		updateIdentity(establishmentId, current, command, requestedEmail);

		Guardian link = findLinkedGuardian(guardianId, studentId);
		guardianRepository.updateLink(guardianId, studentId,
			command.phone() == null ? link.phone() : contact(command.phone(), 40),
			command.postalAddress() == null ? link.postalAddress() : contact(command.postalAddress(), 254),
			command.relationship() == null ? link.relationship() : command.relationship());
		return findLinkedGuardian(guardianId, studentId);
	}

	private void updateIdentity(UUID establishmentId, Guardian current, UpdateGuardianCommand command,
		String requestedEmail) {
		String firstName = command.firstName() == null ? current.firstName() : command.firstName().strip();
		String lastName = command.lastName() == null ? current.lastName() : command.lastName().strip();
		boolean emailChanged = requestedEmail != null && !requestedEmail.equals(current.email());
		if (!emailChanged && firstName.equals(current.firstName()) && lastName.equals(current.lastName())) {
			return;
		}
		if (guardianRepository.hasStudentOutside(current.id(), establishmentId)) {
			throw new GuardianIdentityConflictException(GuardianIdentityConflictException.Reason.GUARDIAN_SHARED);
		}
		if (emailChanged && current.userAccountId() != null) {
			throw new GuardianIdentityConflictException(GuardianIdentityConflictException.Reason.GUARDIAN_EMAIL_LOCKED);
		}
		if (emailChanged && (guardianRepository.findByEmail(requestedEmail).isPresent()
			|| userAccountRepository.findByUsername(requestedEmail).isPresent())) {
			throw new GuardianIdentityConflictException(GuardianIdentityConflictException.Reason.GUARDIAN_EMAIL_IN_USE);
		}
		Guardian updated = guardianRepository.updateIdentity(current.id(), firstName, lastName,
			emailChanged ? requestedEmail : current.email());
		if (emailChanged) {
			invite(updated, establishmentId);
		}
	}

	private Guardian findLinkedGuardian(UUID guardianId, UUID studentId) {
		return guardianRepository.findAllByStudentId(studentId).stream()
			.filter(guardian -> guardian.id().equals(guardianId)).findFirst().orElseThrow(GuardianNotFoundException::new);
	}

    private static String contact(String text,int max) {
        if(text!=null && text.length()>max) { throw new IllegalArgumentException("Contact information is too long"); }
        return text==null || text.isBlank()?null:text.strip();
    }
	@Transactional(readOnly = true)
	public List<Guardian> findByStudent(UUID establishmentId, UUID studentId, EmployeeActor actor) {
		requireAccessibleStudent(establishmentId, studentId, actor);
		return guardianRepository.findAllByStudentId(studentId);
	}

	@Transactional
	public void unlinkFromStudent(UUID establishmentId, UUID studentId, UUID guardianId, EmployeeActor actor) {
		requireAccessibleStudent(establishmentId, studentId, actor);
		if (!guardianRepository.existsLink(guardianId, studentId)) {
			throw new GuardianNotFoundException();
		}
		guardianRepository.unlink(guardianId, studentId);
	}

	@Transactional
	public void acceptInvitation(String token, String rawPassword) {
		if (token == null || token.isBlank() || token.length() > 100 || rawPassword == null || rawPassword.isBlank()
			|| rawPassword.length() < 12 || rawPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
			throw new InvalidGuardianInvitationException();
		}
		Instant now = Instant.now();
		GuardianInvitation invitation = invitationRepository.findByTokenHashForUpdate(hashToken(token))
			.orElseThrow(InvalidGuardianInvitationException::new);
		if (invitation.isAccepted() || !invitation.expiresAt().isAfter(now)) {
			throw new InvalidGuardianInvitationException();
		}
		Guardian guardian = guardianRepository.findByIdForUpdate(invitation.guardianId())
			.orElseThrow(InvalidGuardianInvitationException::new);
		if (!guardian.enabled() || guardian.userAccountId() != null) {
			throw new InvalidGuardianInvitationException();
		}
		try {
			UUID accountId = securityAccountProvisioner.createGuardianAccount(guardian.email(), rawPassword);
			guardianRepository.attachUserAccount(guardian.id(), accountId);
			invitationRepository.markAccepted(new GuardianInvitation(invitation.id(), invitation.guardianId(),
				invitation.tokenHash(), invitation.createdAt(), invitation.expiresAt(), now));
		} catch (DataIntegrityViolationException exception) {
			throw new GuardianInvitationConflictException();
		}
	}

	@Transactional(readOnly = true)
	public List<Student> findChildren(String username) {
		return userAccountRepository.findByUsername(username)
			.filter(account -> account.enabled() && !account.locked())
			.flatMap(account -> guardianRepository.findByUserAccountId(account.id()))
			.filter(guardian -> guardian.enabled())
			.filter(guardian -> guardian.userAccountId() != null)
			.map(guardian -> guardianRepository.findChildren(guardian.id()).stream()
				.filter(student -> licenseApplicationService.canAccessFeature(student.establishmentId(),
					LicenseFeature.PARENT_PORTAL, Instant.now()))
				.toList())
			.orElseGet(List::of);
	}

	@Transactional(readOnly = true)
	public Student findLinkedChild(String username, UUID studentId) {
		Guardian guardian = userAccountRepository.findByUsername(username)
			.filter(account -> account.enabled() && !account.locked())
			.flatMap(account -> guardianRepository.findByUserAccountId(account.id()))
			.filter(Guardian::enabled)
			.filter(item -> item.userAccountId() != null)
			.orElseThrow(GuardianNotFoundException::new);
		return guardianRepository.findLinkedChild(guardian.id(), studentId)
			.orElseThrow(GuardianNotFoundException::new);
	}

	private void requireAccessibleStudent(UUID establishmentId, UUID studentId, EmployeeActor actor) {
		// Les tuteurs font partie du dossier élève : même licence que les autres opérations sur l'élève.
		if (!licenseApplicationService.canAccessFeature(establishmentId, LicenseFeature.STUDENT_RECORDS, Instant.now())) {
			throw new GuardianAccessDeniedException();
		}
		List<Establishment> establishments;
		try {
			establishments = employeeApplicationService.findEstablishments(actor);
		} catch (EmployeeAccessDeniedException exception) {
			throw new GuardianAccessDeniedException();
		}
		if (establishments.stream().noneMatch(establishment -> establishment.enabled()
			&& establishment.id().equals(establishmentId))) {
			throw new GuardianNotFoundException();
		}
		studentRepository.findByIdAndEstablishmentId(studentId, establishmentId)
			.orElseThrow(GuardianNotFoundException::new);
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

	public record GuardianLinkResult(Guardian guardian, String status) {
	}
}
