package com.galactique.gestionecole.tuition.api.dto;

import java.time.Instant;
import java.util.UUID;
import com.galactique.gestionecole.tuition.domain.PaymentPlanTerms;
import com.galactique.gestionecole.tuition.domain.PaymentScheduleRepository.Plan;

public record PaymentPlanResponse(UUID id,UUID establishmentId,UUID feeTypeId,UUID feeId,UUID academicYearId,
    UUID schoolClassId,String enrollmentType,String name,int version,UUID replacesPlanId,boolean defaultPlan,
    boolean enabled,PaymentPlanTerms terms,Instant createdAt,String createdBy,
    java.util.List<UUID> schoolClassIds,java.util.List<UUID> studentIds) {
    public static PaymentPlanResponse from(Plan p) { return new PaymentPlanResponse(p.id(),p.establishmentId(),p.feeTypeId(),p.feeId(),
        p.academicYearId(),p.schoolClassId(),p.enrollmentType(),p.name(),p.version(),p.replacesPlanId(),p.defaultPlan(),p.enabled(),p.terms(),p.createdAt(),p.createdBy(),p.schoolClassIds(),p.studentIds()); }
}
