package com.galactique.gestionecole.onlinepayments.application;

public class OnlinePaymentException extends RuntimeException {
	public enum Reason {
		ONLINE_PAYMENT_UNAVAILABLE("Le paiement en ligne n'est pas ouvert pour cette école."),
		METHOD_UNAVAILABLE("Ce moyen de paiement n'est pas proposé par l'école."),
		INVALID_AMOUNT("Le montant doit être un nombre entier de francs CFA, sans dépasser le reste à payer."),
		INVALID_PHONE("Le numéro doit être un mobile camerounais."),
		PAYMENT_IN_PROGRESS("Un paiement est déjà en cours pour ce frais."),
		PROVIDER_UNAVAILABLE("Le service de paiement ne répond pas. Aucun montant n'a été débité."),
		INVALID_KEY("Le prestataire refuse cette clé."),
		TEST_KEY_REFUSED("Une clé de test inscrirait de faux versements dans les comptes."),
		ENCRYPTION_NOT_CONFIGURED("La plateforme ne peut pas encore enregistrer cette clé en sécurité."),
		NOT_REVIEWABLE("Ce paiement n'attend pas de traitement par l'école.");

		private final String message;

		Reason(String message) { this.message = message; }
	}

	private final Reason reason;

	public OnlinePaymentException(Reason reason) {
		super(reason.message);
		this.reason = reason;
	}

	public Reason reason() { return reason; }
}
