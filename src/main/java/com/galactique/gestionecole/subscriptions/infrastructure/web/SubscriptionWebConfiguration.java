package com.galactique.gestionecole.subscriptions.infrastructure.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class SubscriptionWebConfiguration implements WebMvcConfigurer {
	private final SubscriptionReadOnlyInterceptor readOnlyInterceptor;

	public SubscriptionWebConfiguration(SubscriptionReadOnlyInterceptor readOnlyInterceptor) {
		this.readOnlyInterceptor = readOnlyInterceptor;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		// Les routes /admin, la connexion et les invitations restent hors de ce contrôle.
		// Un accusé de lecture de conversation ne modifie pas les données de l'école.
		registry.addInterceptor(readOnlyInterceptor).addPathPatterns("/api/v1/establishments/**")
			.excludePathPatterns("/api/v1/establishments/*/conversations/*/read");
	}
}
