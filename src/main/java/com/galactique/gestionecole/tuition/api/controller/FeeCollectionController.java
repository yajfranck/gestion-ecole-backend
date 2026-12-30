package com.galactique.gestionecole.tuition.api.controller;

import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.tuition.api.dto.*;
import com.galactique.gestionecole.tuition.application.FeeCollectionService;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/school-years/{academicYearId}/fee-collections")
public class FeeCollectionController {
    private final FeeCollectionService service;
    public FeeCollectionController(FeeCollectionService service) { this.service=service; }

    /** Décrit le formulaire d'encaissement selon le type de frais, l'élève et le modèle applicable. N'écrit rien. */
    @GetMapping("/form")
    @PreAuthorize("hasAuthority('can_payment_record') and hasAuthority('can_tuition_read')")
    public FeeCollectionFormResponse form(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,@RequestParam UUID feeTypeId,
        @RequestParam(required=false) UUID studentId,@RequestParam(required=false) UUID schoolClassId,
        @RequestParam(required=false) UUID paymentPlanId,Authentication auth) {
        return FeeCollectionFormResponse.from(service.form(establishmentId,academicYearId,feeTypeId,studentId,schoolClassId,paymentPlanId,new EmployeeActor(auth.getName())));
    }

    /** Encaisse un frais ; crée la créance manquante et, pour « Autres », le frais individuel décrit. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('can_payment_record') and (#request.otherFee() == null or hasAuthority('can_tuition_create'))"
        + " and (#request.derogationReason() == null or hasAuthority('can_payment_schedule_override'))")
    public FeeCollectionResponse collect(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,
        @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody CollectFeeRequest request,Authentication auth) {
        return FeeCollectionResponse.from(service.collect(establishmentId,academicYearId,key,request.toCommand(),new EmployeeActor(auth.getName())));
    }

    /** Rend dus les frais configurés d'un élève pas encore inscrit, sans encaissement. Peut être répété sans doublon. */
    @PostMapping("/charges")
    @PreAuthorize("hasAuthority('can_enrollment_create')")
    public ApplyTuitionFeeResponse openCharges(@PathVariable UUID establishmentId,@PathVariable UUID academicYearId,
        @Valid @RequestBody OpenChargesRequest request,Authentication auth) {
        return new ApplyTuitionFeeResponse(service.openCharges(establishmentId,academicYearId,request.studentId(),request.schoolClassId(),
            new EmployeeActor(auth.getName())));
    }
}
