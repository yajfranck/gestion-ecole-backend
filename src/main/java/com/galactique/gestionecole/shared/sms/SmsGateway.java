package com.galactique.gestionecole.shared.sms;

/** Fournisseur de SMS. Le numéro est au format E.164. */
public interface SmsGateway {
	/** Faux tant que le fournisseur n'est pas configuré : aucune fonction par SMS n'est alors proposée. */
	boolean available();

	/** Lève une exception si le fournisseur n'a pas accepté le message. */
	void send(String phone, String text);
}
