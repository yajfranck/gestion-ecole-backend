package com.galactique.gestionecole.onlinepayments.infrastructure;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import com.galactique.gestionecole.onlinepayments.application.OnlinePaymentGateway;

/** API Notch Pay : page de paiement hébergée, puis lecture de l'état avec la clé de l'école. */
@Component
public class NotchPayGateway implements OnlinePaymentGateway {
	private static final Logger logger = LoggerFactory.getLogger(NotchPayGateway.class);

	private final RestClient http;

	public NotchPayGateway(@Value("${app.online-payments.notch-pay-url}") String url) {
		var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
		factory.setReadTimeout(Duration.ofSeconds(20));
		this.http = RestClient.builder().requestFactory(factory).baseUrl(url).build();
	}

	@Override
	public boolean accepts(String key) {
		try {
			http.get().uri("/payments?limit=1").header(HttpHeaders.AUTHORIZATION, key).retrieve().toBodilessEntity();
			return true;
		} catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden exception) {
			return false;
		}
	}

	@Override
	public Checkout open(String key, Order order) {
		// Aucun nom d'élève ni de parent n'est transmis au prestataire.
		// Pas de « locked_channel » : la page regroupe Orange et MTN et devient inutilisable si un seul opérateur est imposé.
		Map<?, ?> body = http.post().uri("/payments").header(HttpHeaders.AUTHORIZATION, key).contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("amount", order.amount().longValueExact(), "currency", order.currency(), "phone", order.phone(), "reference", order.id(),
				"description", order.description(), "callback", order.returnUrl()))
			.retrieve().body(Map.class);
		String reference = text(transaction(body), "reference");
		String url = text(body, "authorization_url");
		if (reference == null || url == null || !"https".equals(URI.create(url).getScheme())) {
			throw new IllegalStateException("Unexpected payment provider response");
		}
		return new Checkout(reference, url);
	}

	@Override
	public Transaction find(String key, String reference) {
		Map<?, ?> value = transaction(http.get().uri("/payments/{reference}", reference).header(HttpHeaders.AUTHORIZATION, key).retrieve().body(Map.class));
		String status = text(value, "status");
		return new Transaction(switch (status == null ? "" : status) {
			case "complete" -> State.COMPLETE;
			case "failed" -> State.FAILED;
			case "canceled" -> State.CANCELED;
			case "expired" -> State.EXPIRED;
			case "pending", "processing" -> State.PENDING;
			default -> {
				logger.warn("Unknown payment provider status, payment kept pending");
				yield State.PENDING;
			}
		}, text(value, "trxref"), value.get("amount") == null ? null : new BigDecimal(text(value, "amount")), text(value, "currency"));
	}

	@Override
	public void cancel(String key, String reference) {
		http.delete().uri("/payments/{reference}", reference).header(HttpHeaders.AUTHORIZATION, key).retrieve().toBodilessEntity();
	}

	private static Map<?, ?> transaction(Map<?, ?> body) {
		if (body != null && body.get("transaction") instanceof Map<?, ?> value) {
			return value;
		}
		throw new IllegalStateException("Unexpected payment provider response");
	}

	private static String text(Map<?, ?> value, String key) { return value.get(key) == null ? null : String.valueOf(value.get(key)); }
}
