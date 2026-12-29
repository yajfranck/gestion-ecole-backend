package com.galactique.gestionecole.onlinepayments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.galactique.gestionecole.onlinepayments.application.OnlinePaymentGateway;
import com.galactique.gestionecole.onlinepayments.infrastructure.NotchPayGateway;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;

class NotchPayGatewayTests {
	/** Un opérateur imposé rend la page de Notch Pay inutilisable (« Moyen de paiement indisponible »). */
	@Test
	void opensTheCheckoutWithoutRestrictingTheOperator() throws Exception {
		var sent = new AtomicReference<String>();
		var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/payments", exchange -> {
			sent.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] body = "{\"transaction\":{\"reference\":\"trx.1\"},\"authorization_url\":\"https://pay.example.org/1\"}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(201, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		try {
			var gateway = new NotchPayGateway("http://" + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort());
			var checkout = gateway.open("pk", new OnlinePaymentGateway.Order("order-1", new BigDecimal("10000"), "XAF", "237670000000", "Frais scolaires", "https://school.example.org/payment-return"));

			assertEquals("https://pay.example.org/1", checkout.url());
			assertEquals(10000, JsonPath.<Integer>read(sent.get(), "$.amount"));
			assertEquals("XAF", JsonPath.read(sent.get(), "$.currency"));
			assertFalse(sent.get().contains("locked_"));
		} finally {
			server.stop(0);
		}
	}
}
