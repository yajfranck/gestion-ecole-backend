package com.galactique.gestionecole.tuition.api.dto;

import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.galactique.gestionecole.enrollments.api.dto.EnrollmentFinancialSelectionRequest;

public record EnrollmentFinancePreviewRequest(@NotNull UUID studentId, @NotNull UUID schoolClassId,
    @Size(max=100) List<@NotNull @Valid EnrollmentFinancialSelectionRequest> financialSelections) { }
