package com.galactique.gestionecole.shared.infrastructure.mail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class MailDeliveryTests {
	/** Lit le vrai {@code application.yaml}. */
	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withInitializer(new ConfigDataApplicationContextInitializer())
		.withInitializer(context -> context.getBeanFactory().setConversionService(new ApplicationConversionService()))
		.withPropertyValues("SMTP_HOST=smtp.invalid")
		.withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class));

	@Test
	void messagesAlwaysGoThroughTheConfiguredServer() {
		runner.run(context -> assertThat(context).getBean(JavaMailSender.class)
			.isExactlyInstanceOf(JavaMailSenderImpl.class)
			.extracting(sender -> ((JavaMailSenderImpl) sender).getHost()).isEqualTo("smtp.invalid"));
	}
}
