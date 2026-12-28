package com.galactique.gestionecole.security.application;

/** Un appelant ne peut pas donner, à lui-même ou à d'autres, des droits qu'il n'a pas. */
public class PermissionNotHeldException extends RuntimeException {
	public static final String CODE = "PERMISSION_NOT_HELD";

	public PermissionNotHeldException() {
		super("The caller does not hold the permissions being granted");
	}
}
