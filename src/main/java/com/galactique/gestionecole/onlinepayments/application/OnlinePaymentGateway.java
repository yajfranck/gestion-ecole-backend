package com.galactique.gestionecole.onlinepayments.application;

import java.math.BigDecimal;

/** Prestataire de paiement. Toute panne lève une {@code RuntimeException}. */
public interface OnlinePaymentGateway {
	enum State { PENDING, COMPLETE, FAILED, CANCELED, EXPIRED }

	record Order(String id, BigDecimal amount, String currency, String channel, String phone, String description, String returnUrl) { }

	record Checkout(String reference, String url) { }

	record Transaction(State state, String orderId, BigDecimal amount, String currency) { }

	/** Vrai si le prestataire reconnaît cette clé. */
	boolean accepts(String key);

	Checkout open(String key, Order order);

	Transaction find(String key, String reference);

	/** Sans effet garanti : relire l'état ensuite. */
	void cancel(String key, String reference);
}
