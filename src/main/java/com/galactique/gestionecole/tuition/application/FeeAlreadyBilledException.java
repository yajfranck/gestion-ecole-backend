package com.galactique.gestionecole.tuition.application;

/** Le montant, l'échéance et les classes retirées ne changent plus dès qu'un élève doit le frais. */
public class FeeAlreadyBilledException extends RuntimeException {
	public FeeAlreadyBilledException() {
		super("The amount, due date and targeted classes of a billed fee cannot be changed");
	}
}
