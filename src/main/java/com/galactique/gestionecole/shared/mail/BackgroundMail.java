package com.galactique.gestionecole.shared.mail;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

/** Envois dont la requête n'attend pas le résultat. File bornée : au-delà, la tâche est refusée. */
@Component
public class BackgroundMail {
	private static final Logger logger = LoggerFactory.getLogger(BackgroundMail.class);
	private static final int THREADS = 2;
	private static final int QUEUE_CAPACITY = 500;
	private static final int SHUTDOWN_SECONDS = 30;

	private final ThreadPoolExecutor executor = new ThreadPoolExecutor(THREADS, THREADS, 0, TimeUnit.SECONDS,
		new LinkedBlockingQueue<>(QUEUE_CAPACITY), Thread.ofPlatform().name("background-mail-", 0).daemon().factory());

	/** Lève {@link java.util.concurrent.RejectedExecutionException} si la file est pleine. */
	public void submit(String description, Runnable task) {
		executor.execute(() -> {
			try {
				task.run();
			} catch (RuntimeException exception) {
				logger.warn("Background email failed: {}, cause={}", description, exception.getClass().getSimpleName());
			}
		});
	}

	@PreDestroy
	void shutdown() throws InterruptedException {
		executor.shutdown();
		if (!executor.awaitTermination(SHUTDOWN_SECONDS, TimeUnit.SECONDS)) {
			logger.warn("Background emails abandoned at shutdown: {}", executor.shutdownNow().size());
		}
	}
}
