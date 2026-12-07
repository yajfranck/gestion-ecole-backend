package com.galactique.gestionecole.tuition.api.dto;

import java.math.BigDecimal;
import java.util.List;
import jakarta.validation.constraints.*;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.*;

public final class PaymentScheduleOperations {
    private PaymentScheduleOperations() { }
    public record ReversalResponse(Reversal reversal) { }
    public record HistoryResponse(List<Event> events) { }
    public record ReminderSettingsRequest(boolean enabled,@Min(0) @Max(90) int daysBefore,@Min(1) @Max(365) int repeatDays,@NotBlank @Size(max=60) String zoneId) { }
    public record ReminderSettingsResponse(ReminderSettings settings) { }
    public record NotificationsResponse(List<Notification> notifications) { }
    public record CreditRefundRequest(@NotBlank @Pattern(regexp="[A-Z]{3}") String currency,
        @NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=10,fraction=2) BigDecimal amount,@NotBlank @Size(max=1000) String reason) { }
    public record EnrollmentCancellationRequest(@NotBlank @Size(max=1000) String reason) { }
    public record EnrollmentCancellationResponse(com.galactique.gestionecole.enrollments.api.dto.EnrollmentResponse enrollment,List<PaymentScheduleResponse> schedules) { }
    public record CreditResponse(Credit credit) { }
}
