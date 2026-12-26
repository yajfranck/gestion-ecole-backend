package com.galactique.gestionecole.audit.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.galactique.gestionecole.audit.domain.AuditEvent;
import com.galactique.gestionecole.audit.domain.AuditEventRepository;

/** Écrit chaque événement dans sa propre transaction ; une panne du journal n'atteint jamais l'opération auditée. */
@Service
public class AuditRecorder {
	private static final Logger logger = LoggerFactory.getLogger(AuditRecorder.class);

	private final AuditEventRepository events;
	private final TransactionTemplate separateTransaction;

	public AuditRecorder(AuditEventRepository events, PlatformTransactionManager transactionManager) {
		this.events = events;
		this.separateTransaction = new TransactionTemplate(transactionManager);
		this.separateTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	public void record(AuditEvent event) {
		try {
			separateTransaction.executeWithoutResult(status -> events.add(event));
		} catch (RuntimeException exception) {
			logger.error("Audit event could not be stored: action={}, status={}, requestId={}", event.action(),
				event.status(), event.requestId(), exception);
		}
	}
}
