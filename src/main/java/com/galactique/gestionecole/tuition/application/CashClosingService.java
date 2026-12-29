package com.galactique.gestionecole.tuition.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.shared.ResultPage;
import com.galactique.gestionecole.tuition.application.CashClosingException.Reason;
import com.galactique.gestionecole.tuition.domain.CashClosing;
import com.galactique.gestionecole.tuition.domain.CashClosingRepository;
import com.galactique.gestionecole.tuition.domain.TuitionPaymentMethod;
import com.galactique.gestionecole.tuition.domain.TuitionRepository;

/**
 * Clôture de caisse. Une clôture reprend tous les mouvements du caissier absents des précédentes : un paiement tardif ou une
 * journée oubliée entre donc dans la suivante. La première commence au début du jour.
 */
@Service
public class CashClosingService {
	private static final int MAX_COMMENT = 1000;
	private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999.99");

	/** {@code counted} et {@code openingFloat} valent zéro dans les lignes d'une caisse ouverte. */
	public record OpenDesk(String cashier, Instant since, int operations, List<CashClosing.Line> lines) { }

	/** {@code expected} : montant attendu affiché au caissier, hors fonds de caisse. */
	public record Count(String paymentMethodCode, String currency, BigDecimal expected, BigDecimal openingFloat, BigDecimal counted) { }

	private record Key(String currency, String method) implements Comparable<Key> {
		@Override
		public int compareTo(Key other) {
			int order = currency.compareTo(other.currency);
			return order == 0 ? method.compareTo(other.method) : order;
		}
	}

	private final CashClosingRepository closings;
	private final PaymentScheduleApplicationService schedules;
	private final TuitionRepository tuition;
	private final EstablishmentRepository establishments;
	private final Clock clock;

	public CashClosingService(CashClosingRepository closings, PaymentScheduleApplicationService schedules, TuitionRepository tuition,
		EstablishmentRepository establishments, Clock clock) {
		this.closings = closings;
		this.schedules = schedules;
		this.tuition = tuition;
		this.establishments = establishments;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public OpenDesk current(UUID establishmentId, EmployeeActor actor) {
		schedules.requireSchool(establishmentId, actor);
		var operations = openOperations(establishmentId, actor);
		return new OpenDesk(actor.username(), periodStart(establishmentId, actor), operations.size(), lines(establishmentId, operations));
	}

	@Transactional
	public CashClosing close(UUID establishmentId, List<Count> counts, String comment, EmployeeActor actor) {
		schedules.requireSchool(establishmentId, actor);
		// Deux clôtures simultanées du même caissier : la seconde relit les mouvements restants.
		establishments.findByIdForUpdate(establishmentId).orElseThrow(TuitionNotFoundException::new);
		var operations = openOperations(establishmentId, actor);
		if (operations.isEmpty()) {
			throw new CashClosingException(Reason.NOTHING_TO_CLOSE);
		}
		Map<Key, Count> byKey = new HashMap<>();
		for (Count count : counts) {
			if (byKey.put(new Key(count.currency(), count.paymentMethodCode()), count) != null) {
				throw new TuitionValidationException("Each payment method and currency must be counted once");
			}
		}
		List<CashClosing.Line> lines = new ArrayList<>();
		for (var line : lines(establishmentId, operations)) {
			Count count = byKey.remove(new Key(line.currency(), line.paymentMethodCode()));
			if (count == null || count.expected() == null || count.expected().compareTo(line.expected()) != 0) {
				throw new CashClosingException(Reason.CASH_MOVED);
			}
			BigDecimal opening = count.openingFloat() == null ? BigDecimal.ZERO : amount(count.openingFloat());
			if (opening.signum() != 0 && !CashClosing.CASH.equals(line.paymentMethodCode())) {
				throw new TuitionValidationException("Only cash has an opening float");
			}
			lines.add(new CashClosing.Line(line.paymentMethodCode(), line.paymentMethodName(), line.currency(), opening,
				line.received(), line.returned(), amount(count.counted())));
		}
		if (!byKey.isEmpty()) {
			throw new CashClosingException(Reason.CASH_MOVED);
		}
		String text = comment(comment);
		if (text == null && lines.stream().anyMatch(line -> line.difference().signum() != 0)) {
			throw new CashClosingException(Reason.DIFFERENCE_COMMENT_REQUIRED);
		}
		var closing = new CashClosing(UUID.randomUUID(), establishmentId, actor.username(), periodStart(establishmentId, actor), now(), text,
			null, null, null, lines);
		closings.save(closing, operations.stream().map(CashClosing.Operation::id).toList());
		return find(establishmentId, closing.id());
	}

	/** {@code all} : droit de lire toutes les caisses ; sinon seulement la sienne. */
	@Transactional(readOnly = true)
	public ResultPage<CashClosing> search(UUID establishmentId, LocalDate from, LocalDate to, int page, int size, boolean all, EmployeeActor actor) {
		schedules.requireSchool(establishmentId, actor);
		if (!ResultPage.accepts(page, size, null) || from != null && to != null && to.isBefore(from)) {
			throw new TuitionValidationException("Invalid page, size or date range");
		}
		ZoneId zone = zone(establishmentId, actor);
		return closings.findPage(establishmentId, all ? null : actor.username(), from == null ? null : from.atStartOfDay(zone).toInstant(),
			to == null ? null : to.plusDays(1).atStartOfDay(zone).toInstant(), page, size);
	}

	/** Seconde signature, par une autre personne que le caissier. */
	@Transactional
	public CashClosing verify(UUID establishmentId, UUID id, String comment, EmployeeActor actor) {
		schedules.requireSchool(establishmentId, actor);
		var closing = closings.findForUpdate(establishmentId, id).orElseThrow(TuitionNotFoundException::new);
		if (closing.cashier().equalsIgnoreCase(actor.username())) {
			throw new CashClosingException(Reason.SELF_VERIFICATION);
		}
		if (closing.verifiedAt() != null) {
			throw new CashClosingException(Reason.ALREADY_VERIFIED);
		}
		closings.verify(id, actor.username(), now(), comment(comment));
		return find(establishmentId, id);
	}

	private List<CashClosing.Operation> openOperations(UUID establishmentId, EmployeeActor actor) {
		Instant first = closings.firstPeriodStart(establishmentId, actor.username()).orElseGet(() -> startOfDay(establishmentId, actor));
		return closings.findOpenOperations(establishmentId, actor.username(), first);
	}

	private Instant periodStart(UUID establishmentId, EmployeeActor actor) {
		return closings.lastClosedAt(establishmentId, actor.username()).orElseGet(() -> startOfDay(establishmentId, actor));
	}

	private Instant startOfDay(UUID establishmentId, EmployeeActor actor) {
		ZoneId zone = zone(establishmentId, actor);
		return LocalDate.ofInstant(clock.instant(), zone).atStartOfDay(zone).toInstant();
	}

	private ZoneId zone(UUID establishmentId, EmployeeActor actor) {
		return ZoneId.of(schedules.reminderSettings(establishmentId, actor).zoneId());
	}

	private List<CashClosing.Line> lines(UUID establishmentId, List<CashClosing.Operation> operations) {
		Map<String, String> names = new HashMap<>();
		for (TuitionPaymentMethod method : tuition.findPaymentMethods(establishmentId)) {
			names.put(method.code(), method.name());
		}
		Map<Key, List<BigDecimal>> amounts = new TreeMap<>();
		operations.forEach(operation -> amounts.computeIfAbsent(new Key(operation.currency(), operation.paymentMethodCode()),
			key -> new ArrayList<>()).add(operation.amount()));
		return amounts.entrySet().stream().map(entry -> {
			BigDecimal received = entry.getValue().stream().filter(amount -> amount.signum() > 0).reduce(BigDecimal.ZERO, BigDecimal::add);
			BigDecimal returned = entry.getValue().stream().filter(amount -> amount.signum() < 0).reduce(BigDecimal.ZERO, BigDecimal::add).negate();
			String code = entry.getKey().method();
			return new CashClosing.Line(code, names.getOrDefault(code, code), entry.getKey().currency(), BigDecimal.ZERO, received, returned,
				BigDecimal.ZERO);
		}).toList();
	}

	private CashClosing find(UUID establishmentId, UUID id) {
		return closings.find(establishmentId, id).orElseThrow(TuitionNotFoundException::new);
	}

	private static BigDecimal amount(BigDecimal value) {
		if (value == null || value.signum() < 0 || value.compareTo(MAX_AMOUNT) > 0 || value.stripTrailingZeros().scale() > 2) {
			throw new TuitionValidationException("Amounts must be positive with at most two decimals");
		}
		return value;
	}

	private static String comment(String value) {
		String text = value == null || value.isBlank() ? null : value.strip();
		if (text != null && text.length() > MAX_COMMENT) {
			throw new TuitionValidationException("A comment must not exceed 1000 characters");
		}
		return text;
	}

	private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
}
