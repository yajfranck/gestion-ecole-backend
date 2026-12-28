package com.galactique.gestionecole.security.infrastructure.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClientAddressTests {
	/** L'adresse d'un proxy interne est commune à tous les clients : la limiter bloquerait tout le monde. */
	@ParameterizedTest
	@ValueSource(strings = {"127.0.0.1", "10.1.2.3", "172.18.0.4", "192.168.1.9", "169.254.1.1", "100.64.0.1", "::1", "fe80::1", "fd00::1",
		"::ffff:10.0.0.1", "example.org", ""})
	void internalOrUnreadableAddressesAreNotLimited(String address) {
		assertTrue(ClientAddress.of(address).isEmpty());
	}

	@Test
	void publicAddressesAreLimitedAndAnIpv6SubscriberCountsOnce() {
		assertEquals(Optional.of("203.0.113.7"), ClientAddress.of("203.0.113.7"));
		assertEquals(Optional.of("203.0.113.7"), ClientAddress.of("::ffff:203.0.113.7"));
		assertEquals(ClientAddress.of("2001:db8:1:2::1"), ClientAddress.of("2001:db8:1:2:ffff::9"));
		assertTrue(ClientAddress.of("2001:db8:1:2::1").isPresent());
		assertTrue(!ClientAddress.of("2001:db8:1:3::1").equals(ClientAddress.of("2001:db8:1:2::1")));
	}
}
