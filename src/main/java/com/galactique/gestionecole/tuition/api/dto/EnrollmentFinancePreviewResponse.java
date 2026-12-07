package com.galactique.gestionecole.tuition.api.dto;

import java.util.List;
import java.util.UUID;
import com.galactique.gestionecole.tuition.application.PaymentScheduleApplicationService.EnrollmentPreview;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleCalculator;

public record EnrollmentFinancePreviewResponse(UUID studentId,UUID academicYearId,List<FeePreview> fees) {
    public record FeePreview(TuitionFeeResponse fee,List<PaymentPlanResponse> allowedPlans,UUID selectedPlanId,
        PaymentScheduleCalculator.Result calculation,boolean approvalRequired,boolean selectionRequired,boolean locked) { }
    public static EnrollmentFinancePreviewResponse from(EnrollmentPreview preview) {
        return new EnrollmentFinancePreviewResponse(preview.studentId(),preview.academicYearId(),preview.fees().stream().map(f->
            new FeePreview(TuitionFeeResponse.from(f.fee()),f.allowedPlans().stream().map(PaymentPlanResponse::from).toList(),
                f.selectedPlanId(),f.calculation(),f.approvalRequired(),f.selectionRequired(),f.locked())).toList());
    }
}
