package com.galactique.gestionecole.security.infrastructure.security;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Adresse publique de l'appelant, établie par le conteneur ({@code server.forward-headers-strategy}). Vide pour une
 * adresse interne : c'est alors celle d'un proxy, commune à tous les clients, qu'il ne faut pas limiter.
 */
public final class ClientAddress {
	private static final Pattern LITERAL = Pattern.compile("[0-9a-fA-F:.]+(%.*)?");
	private static final int IPV6_NETWORK_BYTES = 8;

	private ClientAddress() {
	}

	public static Optional<String> of(HttpServletRequest request) {
		return of(request.getRemoteAddr());
	}

	static Optional<String> of(String remoteAddress) {
		// Une adresse littérale uniquement : aucun nom ne doit déclencher de requête DNS.
		if (remoteAddress == null || !LITERAL.matcher(remoteAddress).matches()) {
			return Optional.empty();
		}
		try {
			InetAddress address = InetAddress.getByName(remoteAddress);
			byte[] bytes = address.getAddress();
			boolean uniqueLocal = address instanceof Inet6Address && (bytes[0] & 0xfe) == 0xfc;
			boolean sharedSpace = bytes.length == 4 && bytes[0] == 100 && (bytes[1] & 0xc0) == 64;
			if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
				|| address.isAnyLocalAddress() || uniqueLocal || sharedSpace) {
				return Optional.empty();
			}
			// Un abonné IPv6 dispose d'un réseau /64 entier : ses adresses comptent pour une seule.
			return Optional.of(address instanceof Inet6Address
				? HexFormat.of().formatHex(Arrays.copyOf(bytes, IPV6_NETWORK_BYTES)) : address.getHostAddress());
		} catch (UnknownHostException exception) {
			return Optional.empty();
		}
	}
}
