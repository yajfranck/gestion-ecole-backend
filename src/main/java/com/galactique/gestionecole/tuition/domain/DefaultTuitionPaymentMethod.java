package com.galactique.gestionecole.tuition.domain;

public enum DefaultTuitionPaymentMethod {
	CASH("ESPECE"),
	ORANGE_MONEY("ORANGE MONEY"),
	MTN_MOBILE_MONEY("MTN MOBILE MONEY"),
	BANK_TRANSFER("VIREMENT BANCAIRE"),
    OTHER("AUTRE");

	private final String label;

	DefaultTuitionPaymentMethod(String label) {
		this.label = label;
	}

	public String label() { return label; }
}
