package com.galactique.gestionecole.tuition.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import com.galactique.gestionecole.tuition.domain.PaymentChange;

public final class PaymentChangeDtos {
    private PaymentChangeDtos() { }
    public record PaymentPlanChangeRequest(@NotNull @Valid CreatePaymentPlanRequest plan,@NotBlank @Size(max=1000) String reason) { }
    public record ApprovalRequest(@Size(max=1000) String comment) { }
    public record RejectionRequest(@NotBlank @Size(max=1000) String comment) { }
    public record PendingCountResponse(long count) { }
    public record SettingsRequest(@NotNull Boolean approvalRequired,UUID delegateEmployeeId) { }
    /** {@code ownRequest} : l'appelant est l'auteur de la demande et ne peut donc pas la valider. */
    public record PaymentChangeResponse(UUID id,PaymentChange.Kind kind,PaymentChange.Status status,String title,List<PaymentChange.Detail> details,
        String reason,String requestedBy,Instant requestedAt,String reviewedBy,Instant reviewedAt,String reviewComment,UUID resultId,boolean ownRequest) {
        public static PaymentChangeResponse from(PaymentChange c,String username) {
            return new PaymentChangeResponse(c.id(),c.kind(),c.status(),c.title(),c.details(),c.reason(),c.requestedBy(),c.requestedAt(),
                c.reviewedBy(),c.reviewedAt(),c.reviewComment(),c.resultId(),c.requestedBy().equalsIgnoreCase(username));
        }
    }
}
