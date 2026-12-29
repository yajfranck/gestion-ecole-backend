package com.galactique.gestionecole.support;

import java.util.List;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

/**
 * Réduit le coût BCrypt dans tous les contextes Spring de test : au coût de production, le hachage
 * des mots de passe occupait environ la moitié du CPU de la suite. Enregistrée dans
 * META-INF/spring.factories ; le coût de production est vérifié par SecurityConfigurationTests.
 */
public class FastPasswordEncoderCustomizerFactory implements ContextCustomizerFactory {
	private static final int MINIMUM_STRENGTH = 4;

	@Override
	public ContextCustomizer createContextCustomizer(Class<?> testClass,
		List<ContextConfigurationAttributes> configAttributes) {
		return new FastPasswordEncoderCustomizer();
	}

	// Un record sans état : son égalité préserve le partage des contextes entre classes de test.
	private record FastPasswordEncoderCustomizer() implements ContextCustomizer {
		@Override
		public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration config) {
			// Les rappels se testent par un appel direct : le traitement périodique ajouterait des lignes en cours de test.
			TestPropertyValues.of("app.tuition.reminders.initial-delay-ms=86400000").applyTo(context);
			context.getBeanFactory().addBeanPostProcessor(new BeanPostProcessor() {
				@Override
				public Object postProcessAfterInitialization(Object bean, String beanName) {
					return bean instanceof BCryptPasswordEncoder ? new BCryptPasswordEncoder(MINIMUM_STRENGTH) : bean;
				}
			});
		}
	}
}
