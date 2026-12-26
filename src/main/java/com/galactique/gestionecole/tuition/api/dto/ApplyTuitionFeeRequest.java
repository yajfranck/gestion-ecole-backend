package com.galactique.gestionecole.tuition.api.dto;

import jakarta.validation.constraints.Size;

public record ApplyTuitionFeeRequest(@Size(max = 1000) String deferralApprovalReason) {
}
