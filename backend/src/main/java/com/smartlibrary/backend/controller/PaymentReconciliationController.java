package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.dto.PaymentReconciliationResponse;
import com.smartlibrary.backend.dto.ResolveReconciliationRequest;
import com.smartlibrary.backend.entity.ReconciliationStatus;
import com.smartlibrary.backend.service.PaymentReconciliationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Admin-only REST controller for reviewing and resolving Razorpay payment reconciliation anomalies.
 */
@RestController
@RequestMapping("/api/payments/reconciliations")
@PreAuthorize("hasRole('ADMIN')")
public class PaymentReconciliationController {

    private final PaymentReconciliationService paymentReconciliationService;

    public PaymentReconciliationController(PaymentReconciliationService paymentReconciliationService) {
        this.paymentReconciliationService = paymentReconciliationService;
    }

    @GetMapping
    public ResponseEntity<List<PaymentReconciliationResponse>> listReconciliations(
            @RequestParam(value = "status", required = false) List<ReconciliationStatus> statuses
    ) {
        return ResponseEntity.ok(paymentReconciliationService.listReconciliations(statuses));
    }

    @PutMapping("/{id}/resolve")
    public ResponseEntity<PaymentReconciliationResponse> resolveReconciliation(
            @PathVariable Long id,
            @Valid @RequestBody ResolveReconciliationRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                paymentReconciliationService.resolveReconciliation(id, request, authentication.getName())
        );
    }
}
