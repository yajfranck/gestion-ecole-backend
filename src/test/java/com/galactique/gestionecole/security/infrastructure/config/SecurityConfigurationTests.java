package com.galactique.gestionecole.security.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SecurityConfigurationTests {
	// Les contextes de test utilisent un coût réduit : seul ce test protège le coût de production.
	@Test
	void productionPasswordEncoderKeepsBcryptStrengthTen() {
		assertThat(new SecurityConfiguration().passwordEncoder().encode("Password-123")).startsWith("$2a$10$");
	}
}
