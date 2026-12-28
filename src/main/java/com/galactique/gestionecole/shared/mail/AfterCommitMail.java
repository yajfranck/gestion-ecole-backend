package com.galactique.gestionecole.shared.mail;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Envoie les e-mails d'une opération une fois sa transaction terminée : un serveur SMTP lent ne retient ni verrou
 * ni connexion à la base.
 */
@Component
public class AfterCommitMail {
	private static final Logger logger = LoggerFactory.getLogger(AfterCommitMail.class);

	private record Delivery(Runnable message, Runnable onSent, Runnable onFailure) { }

	private final ThreadLocal<List<Delivery>> pending = new ThreadLocal<>();
	private final TransactionTemplate transaction;

	public AfterCommitMail(PlatformTransactionManager transactionManager) {
		this.transaction = new TransactionTemplate(transactionManager);
	}

	/** Exécute {@code work} dans une transaction, puis envoie ses e-mails. Un appel imbriqué rejoint l'opération englobante. */
	public <T> T execute(Supplier<T> work) {
		if (pending.get() != null || TransactionSynchronizationManager.isActualTransactionActive()) {
			return transaction.execute(status -> work.get());
		}
		List<Delivery> deliveries = new ArrayList<>();
		pending.set(deliveries);
		T result;
		try {
			result = transaction.execute(status -> work.get());
		} finally {
			pending.remove();
		}
		deliveries.forEach(this::deliver);
		return result;
	}

	/**
	 * Programme un e-mail. {@code onSent} et {@code onFailure} s'exécutent chacun dans leur transaction ; un échec est
	 * ensuite relancé à l'appelant de {@link #execute}. Hors de {@code execute}, l'envoi est immédiat et son échec annule
	 * la transaction en cours.
	 */
	public void send(Runnable message, Runnable onSent, Runnable onFailure) {
		List<Delivery> deliveries = pending.get();
		if (deliveries == null) {
			message.run();
			onSent.run();
		} else {
			deliveries.add(new Delivery(message, onSent, onFailure));
		}
	}

	private void deliver(Delivery delivery) {
		try {
			delivery.message().run();
		} catch (RuntimeException exception) {
			try {
				transaction.executeWithoutResult(status -> delivery.onFailure().run());
			} catch (RuntimeException compensation) {
				logger.error("Unsent email could not be compensated", compensation);
				exception.addSuppressed(compensation);
			}
			throw exception;
		}
		transaction.executeWithoutResult(status -> delivery.onSent().run());
	}
}
