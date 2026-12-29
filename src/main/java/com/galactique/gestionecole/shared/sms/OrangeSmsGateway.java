package com.galactique.gestionecole.shared.sms;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** API SMS d'Orange : jeton OAuth « client credentials », puis envoi depuis le numéro attribué au contrat. */
@Component
public class OrangeSmsGateway implements SmsGateway {
	private final RestClient http;
	private final String url;
	private final String clientId;
	private final String clientSecret;
	private final String sender;
	private final String senderName;
	private final Clock clock;
	private String token;
	private Instant tokenExpiresAt = Instant.EPOCH;

	public OrangeSmsGateway(@Value("${app.sms.orange.url}") String url, @Value("${app.sms.orange.client-id}") String clientId,
		@Value("${app.sms.orange.client-secret}") String clientSecret, @Value("${app.sms.orange.sender}") String sender,
		@Value("${app.sms.orange.sender-name}") String senderName, Clock clock) {
		var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
		factory.setReadTimeout(Duration.ofSeconds(15));
		this.http = RestClient.builder().requestFactory(factory).build();
		this.url = url;
		this.clientId = clientId;
		this.clientSecret = clientSecret;
		this.sender = sender;
		this.senderName = senderName;
		this.clock = clock;
	}

	@Override
	public boolean available() { return !clientId.isBlank() && !clientSecret.isBlank() && !sender.isBlank(); }

	@Override
	public void send(String phone, String text) {
		if (!available()) {
			throw new IllegalStateException("SMS provider is not configured");
		}
		try {
			post(phone, text);
		} catch (HttpClientErrorException.Unauthorized exception) {
			// Jeton révoqué avant son terme : un seul nouvel essai avec un jeton neuf.
			forgetToken();
			post(phone, text);
		}
	}

	private void post(String phone, String text) {
		Map<String, Object> message = new LinkedHashMap<>();
		message.put("address", "tel:" + phone);
		message.put("senderAddress", "tel:" + sender);
		if (!senderName.isBlank()) {
			message.put("senderName", senderName);
		}
		message.put("outboundSMSTextMessage", Map.of("message", plain(text)));
		http.post().uri(URI.create(url + "/smsmessaging/v1/outbound/" + URLEncoder.encode("tel:" + sender, StandardCharsets.UTF_8) + "/requests"))
			.headers(headers -> headers.setBearerAuth(token())).contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("outboundSMSMessageRequest", message)).retrieve().toBodilessEntity();
	}

	private synchronized String token() {
		if (token == null || !tokenExpiresAt.isAfter(clock.instant())) {
			Map<?, ?> response = http.post().uri(URI.create(url + "/oauth/v3/token")).headers(headers -> headers.setBasicAuth(clientId, clientSecret))
				.contentType(MediaType.APPLICATION_FORM_URLENCODED).body("grant_type=client_credentials").retrieve().body(Map.class);
			if (response == null || !(response.get("access_token") instanceof String value)) {
				throw new IllegalStateException("SMS provider returned no access token");
			}
			long seconds = Long.parseLong(String.valueOf(response.get("expires_in")));
			token = value;
			tokenExpiresAt = clock.instant().plusSeconds(Math.max(0, seconds - 60));
		}
		return token;
	}

	private synchronized void forgetToken() { token = null; }

	/** Sans accent : un seul caractère hors alphabet GSM réduit le SMS à 70 caractères et double son prix. */
	static String plain(String text) {
		return Normalizer.normalize(text.replace('’', '\'').replace('–', '-').replace("œ", "oe").replace('\u00A0', ' '), Normalizer.Form.NFD)
			.replaceAll("\\p{M}", "").replaceAll("[^\\x20-\\x7E\\n]", "?");
	}
}
