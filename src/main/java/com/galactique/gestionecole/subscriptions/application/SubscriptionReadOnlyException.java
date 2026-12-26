package com.galactique.gestionecole.subscriptions.application;

/** L'abonnement de l'école est suspendu ou terminé : seules la lecture et les exports restent possibles. */
public class SubscriptionReadOnlyException extends RuntimeException {
	public static final String CODE = "SUBSCRIPTION_READ_ONLY";
}
