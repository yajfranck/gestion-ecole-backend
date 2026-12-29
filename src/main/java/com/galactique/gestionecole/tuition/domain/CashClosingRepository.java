package com.galactique.gestionecole.tuition.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.galactique.gestionecole.shared.ResultPage;

public interface CashClosingRepository {
	/** Début de la première période du caissier : rien d'antérieur n'est réclamé. */
	Optional<Instant> firstPeriodStart(UUID establishmentId, String cashier);

	Optional<Instant> lastClosedAt(UUID establishmentId, String cashier);

	/** Mouvements du caissier depuis {@code since} absents de toute clôture. */
	List<CashClosing.Operation> findOpenOperations(UUID establishmentId, String cashier, Instant since);

	void save(CashClosing closing, Collection<UUID> operationIds);

	Optional<CashClosing> find(UUID establishmentId, UUID id);

	Optional<CashClosing> findForUpdate(UUID establishmentId, UUID id);

	/** {@code cashier} null : toutes les caisses. {@code from} inclus, {@code until} exclu, facultatifs. */
	ResultPage<CashClosing> findPage(UUID establishmentId, String cashier, Instant from, Instant until, int page, int size);

	void verify(UUID id, String username, Instant at, String comment);
}
