package com.galactique.gestionecole.shared.mail;

import java.util.ArrayList;
import java.util.List;

/**
 * Contenu d'un e-mail, sans mise en forme : {@link BrandedMailSender} en tire les versions HTML et texte. Les valeurs
 * sont du texte brut, échappé au rendu.
 */
public final class MailContent {
	record Detail(String label, String value) { }

	final String subject;
	final String title;
	/** Nom de l'école au nom de laquelle le message part ; {@code null} pour un message de la plateforme. */
	String school;
	String recipient;
	final List<String> paragraphs = new ArrayList<>();
	String quoteLabel;
	String quote;
	String detailsLabel;
	List<Detail> details = List.of();
	String actionLabel;
	String actionUrl;
	final List<String> notes = new ArrayList<>();

	private MailContent(String subject, String title) {
		this.subject = subject;
		this.title = title;
	}

	public static MailContent of(String subject, String title) {
		return new MailContent(subject, title);
	}

	public MailContent school(String name) {
		this.school = name;
		return this;
	}

	public MailContent recipient(String firstName) {
		this.recipient = firstName;
		return this;
	}

	public MailContent paragraph(String text) {
		paragraphs.add(text);
		return this;
	}

	/** Texte libre repris tel quel, retours à la ligne compris. */
	public MailContent quote(String label, String text) {
		this.quoteLabel = label;
		this.quote = text;
		return this;
	}

	/** Liste de couples libellé/valeur, ajoutés avec {@link #detail}. */
	public MailContent details(String label) {
		this.detailsLabel = label;
		this.details = new ArrayList<>();
		return this;
	}

	public MailContent detail(String label, String value) {
		details.add(new Detail(label, value));
		return this;
	}

	public MailContent action(String label, String url) {
		this.actionLabel = label;
		this.actionUrl = url;
		return this;
	}

	/** Précision affichée sous le bouton : durée de validité, message non sollicité. */
	public MailContent note(String text) {
		notes.add(text);
		return this;
	}
}
