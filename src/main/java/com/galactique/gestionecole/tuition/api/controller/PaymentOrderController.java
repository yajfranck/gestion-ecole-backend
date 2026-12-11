package com.galactique.gestionecole.tuition.api.controller;

import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.tuition.api.dto.PaymentOrderRequest;
import com.galactique.gestionecole.tuition.application.PaymentOrderConfigurationService;
import com.galactique.gestionecole.tuition.domain.PaymentOrder;

@RestController
@RequestMapping("/api/v1/establishments/{establishmentId}/tuition-fee-types/payment-order")
public class PaymentOrderController {
    private final PaymentOrderConfigurationService service;
    public PaymentOrderController(PaymentOrderConfigurationService service) { this.service=service; }
    @GetMapping @PreAuthorize("hasAuthority('can_tuition_fee_type_read')")
    public PaymentOrder.Configuration get(@PathVariable UUID establishmentId,Authentication auth) {
        return service.get(establishmentId,new EmployeeActor(auth.getName()));
    }
    @PutMapping @PreAuthorize("hasAuthority('can_tuition_fee_type_update')")
    public PaymentOrder.Configuration save(@PathVariable UUID establishmentId,@Valid @RequestBody PaymentOrderRequest request,Authentication auth) {
        return service.save(establishmentId,request.enabled(),request.mode(),request.version(),
            request.feeTypes().stream().map(t->new PaymentOrderConfigurationService.Entry(t.feeTypeId(),t.blocking())).toList(),new EmployeeActor(auth.getName()));
    }
}
