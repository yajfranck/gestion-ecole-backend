package com.galactique.gestionecole.shared.infrastructure.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;

/** En mode {@code log}, remplace l'expéditeur SMTP que Spring Boot crée par défaut. */
@Configuration(proxyBeanMethods = false)
public class MailDeliveryConfiguration {
	private static final Logger logger = LoggerFactory.getLogger(MailDeliveryConfiguration.class);

	/** La conversion en énumération refuse le démarrage si la valeur est inconnue. */
	MailDeliveryConfiguration(@Value("${app.mail.delivery:log}") MailDelivery delivery) {
		if (delivery == MailDelivery.LOG) {
			logger.warn("app.mail.delivery=log : aucun e-mail n'est envoyé, les messages et leurs liens d'invitation sont écrits dans les logs");
		}
	}

	@Bean
	@ConditionalOnProperty(name = "app.mail.delivery", havingValue = "log", matchIfMissing = true)
	JavaMailSender loggingMailSender() {
		return new LoggingMailSender();
	}
}
