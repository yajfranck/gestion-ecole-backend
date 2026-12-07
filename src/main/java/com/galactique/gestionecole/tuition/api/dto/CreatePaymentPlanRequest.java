package com.galactique.gestionecole.tuition.api.dto;

import java.util.UUID;
import jakarta.validation.constraints.*;
import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms;

public record CreatePaymentPlanRequest(@NotNull UUID feeTypeId, UUID feeId, UUID academicYearId,
    UUID schoolClassId, @Pattern(regexp="NEW|RENEWAL") String enrollmentType,
    @NotBlank @Size(max=120) String name, Boolean defaultPlan, UUID replacesPlanId,
    @NotNull PaymentPlanTerms terms) { }
