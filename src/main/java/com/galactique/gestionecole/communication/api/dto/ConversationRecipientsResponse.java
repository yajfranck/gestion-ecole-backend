package com.galactique.gestionecole.communication.api.dto;

import java.util.List;

import com.galactique.gestionecole.communication.domain.ConversationRecipients;
import com.galactique.gestionecole.communication.domain.ConversationRecipients.EmployeeRecipient;
import com.galactique.gestionecole.communication.domain.ConversationRecipients.GuardianRecipient;

public record ConversationRecipientsResponse(List<EmployeeRecipient> employees, List<GuardianRecipient> guardians) {
	public static ConversationRecipientsResponse from(ConversationRecipients recipients) {
		return new ConversationRecipientsResponse(recipients.employees(), recipients.guardians());
	}
}
