package com.galactique.gestionecole.security.application;

public class PhoneAccessException extends RuntimeException {
	public enum Reason { INVALID_PHONE, INVALID_CODE, TOO_MANY_CODES, PHONE_IN_USE, NOT_A_PARENT_ACCOUNT, PHONE_LOGIN_UNAVAILABLE, PHONE_IS_ONLY_ACCESS, SMS_NOT_SENT }

	private final Reason reason;

	public PhoneAccessException(Reason reason) {
		super(reason.name());
		this.reason = reason;
	}

	public Reason reason() { return reason; }
}
