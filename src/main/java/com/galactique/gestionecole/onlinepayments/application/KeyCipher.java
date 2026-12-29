package com.galactique.gestionecole.onlinepayments.application;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Chiffre les clés des écoles (AES-256-GCM). Le texte chiffré est lié à son compte : copié sur un autre, il est illisible. */
@Component
public class KeyCipher {
	private static final int IV = 12;
	private static final SecureRandom RANDOM = new SecureRandom();

	private final SecretKeySpec key;

	public KeyCipher(@Value("${app.online-payments.encryption-key}") String encoded) {
		byte[] bytes = encoded.isBlank() ? null : Base64.getDecoder().decode(encoded.strip());
		if (bytes != null && bytes.length != 32) {
			throw new IllegalStateException("app.online-payments.encryption-key must be 32 bytes encoded in Base64");
		}
		this.key = bytes == null ? null : new SecretKeySpec(bytes, "AES");
	}

	public boolean available() { return key != null; }

	public String encrypt(String value, UUID accountId) {
		byte[] iv = new byte[IV];
		RANDOM.nextBytes(iv);
		byte[] encrypted = run(Cipher.ENCRYPT_MODE, iv, value.getBytes(StandardCharsets.UTF_8), accountId);
		return Base64.getEncoder().encodeToString(ByteBuffer.allocate(IV + encrypted.length).put(iv).put(encrypted).array());
	}

	public String decrypt(String value, UUID accountId) {
		byte[] bytes = Base64.getDecoder().decode(value);
		return new String(run(Cipher.DECRYPT_MODE, java.util.Arrays.copyOf(bytes, IV), java.util.Arrays.copyOfRange(bytes, IV, bytes.length), accountId),
			StandardCharsets.UTF_8);
	}

	private byte[] run(int mode, byte[] iv, byte[] input, UUID accountId) {
		if (key == null) {
			throw new OnlinePaymentException(OnlinePaymentException.Reason.ENCRYPTION_NOT_CONFIGURED);
		}
		try {
			var cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(mode, key, new GCMParameterSpec(128, iv));
			cipher.updateAAD(accountId.toString().getBytes(StandardCharsets.US_ASCII));
			return cipher.doFinal(input);
		} catch (GeneralSecurityException exception) {
			throw new IllegalStateException("Payment key cannot be processed", exception);
		}
	}
}
