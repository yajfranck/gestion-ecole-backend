package com.galactique.gestionecole.audit.infrastructure.web;

import java.time.Clock;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.galactique.gestionecole.audit.application.AuditRecorder;

@Configuration
public class AuditWebConfiguration implements WebMvcConfigurer {
	/** La chaîne Spring Security est enregistrée à l'ordre -100 : le journal doit l'entourer. */
	private static final int BEFORE_SECURITY = -110;

	@Bean
	FilterRegistrationBean<AuditRequestFilter> auditRequestFilter(AuditRecorder recorder, Clock clock) {
		var registration = new FilterRegistrationBean<>(new AuditRequestFilter(recorder, clock));
		registration.setOrder(BEFORE_SECURITY);
		registration.addUrlPatterns("/api/*");
		return registration;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(new AuditRequestInterceptor()).order(Ordered.HIGHEST_PRECEDENCE);
	}
}
