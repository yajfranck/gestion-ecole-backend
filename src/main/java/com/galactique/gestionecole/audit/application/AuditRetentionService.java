package com.galactique.gestionecole.audit.application;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.galactique.gestionecole.audit.domain.AuditEventRepository;

/** Supprime les événements qui dépassent la durée de conservation. Sans risque si plusieurs instances l'exécutent. */
@Service
public class AuditRetentionService {
	private static final Logger logger = LoggerFactory.getLogger(AuditRetentionService.class);

	private final AuditEventRepository events;
	private final AuditSettings settings;
	private final Clock clock;

	public AuditRetentionService(AuditEventRepository events, AuditSettings settings, Clock clock) {
		this.events = events;
		this.settings = settings;
		this.clock = clock;
	}

	/** Premier passage peu après le démarrage : des redémarrages fréquents ne repoussent pas la purge. */
	@Scheduled(fixedDelayString = "${app.audit.purge-interval:PT24H}", initialDelayString = "PT5M")
	@Transactional
	public void purgeExpired() {
		Instant retainedSince = settings.retainedSince(clock.instant());
		int deleted = events.deleteBefore(retainedSince);
		if (deleted > 0) {
			logger.info("Audit retention: {} events before {} deleted", deleted, retainedSince);
		}
	}
}
