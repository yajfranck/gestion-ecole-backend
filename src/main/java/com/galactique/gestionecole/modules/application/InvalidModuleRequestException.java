package com.galactique.gestionecole.modules.application;

public class InvalidModuleRequestException extends RuntimeException {
	public InvalidModuleRequestException(String message) {
		super(message);
	}
}
