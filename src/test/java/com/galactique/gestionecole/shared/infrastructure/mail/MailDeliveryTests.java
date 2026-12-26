package com.galactique.gestionecole.shared.infrastructure.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;

@ExtendWith(OutputCaptureExtension.class)
class MailDeliveryTests {
	/** Lit le vrai {@code application.yaml} ; l'hôte SMTP est injoignable, un envoi réel échouerait. */
	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withInitializer(new ConfigDataApplicationContextInitializer())
		.withInitializer(context -> context.getBeanFactory().setConversionService(new ApplicationConversionService()))
		.withPropertyValues("SMTP_HOST=smtp.invalid")
		.withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
		.withUserConfiguration(MailDeliveryConfiguration.class);

	@Test
	void smtpModeUsesTheConfiguredServer() {
		runner.withPropertyValues("MAIL_DELIVERY=smtp").run(context -> assertThat(context).getBean(JavaMailSender.class)
			.isExactlyInstanceOf(JavaMailSenderImpl.class)
			.extracting(sender -> ((JavaMailSenderImpl) sender).getHost()).isEqualTo("smtp.invalid"));
	}

	@Test
	void messagesAreWrittenToTheLogsByDefault(CapturedOutput output) {
		runner.run(context -> {
			var message = new SimpleMailMessage();
			message.setFrom("ecole@example.test");
			message.setTo("parent@example.test");
			message.setSubject("Invitation à l'espace famille");
			message.setText("Créez votre accès :\nhttp://localhost:4200/accept#token=essai");
			context.getBean(JavaMailSender.class).send(message);

			assertThat(output).contains("De : ecole@example.test", "À : parent@example.test",
				"Objet : Invitation à l'espace famille", "Pièces jointes : aucune",
				"Créez votre accès :\nhttp://localhost:4200/accept#token=essai");
			context.getBean(JavaMailSenderImpl.class).testConnection();
		});
	}

	@Test
	void logModeNamesAttachmentsWithoutWritingTheirContent(CapturedOutput output) {
		runner.withPropertyValues("MAIL_DELIVERY=LOG").run(context -> {
			var sender = context.getBean(JavaMailSender.class);
			var message = sender.createMimeMessage();
			var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
			helper.setFrom("ecole@example.test");
			helper.setTo("parent@example.test");
			helper.setSubject("Certificat de scolarité");
			helper.setText("Voir la pièce jointe.");
			helper.addAttachment("certificat-élève.pdf", new ByteArrayResource("contenu-du-pdf".getBytes(StandardCharsets.UTF_8)), "application/pdf");
			sender.send(message);

			assertThat(output).contains("Pièces jointes : certificat-élève.pdf", "Voir la pièce jointe.")
				.doesNotContain("contenu-du-pdf");
		});
	}

	@Test
	void anUnknownValuePreventsStartup() {
		runner.withPropertyValues("MAIL_DELIVERY=fichier").run(context -> assertThat(context).hasFailed());
	}
}
