package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.dto.CreateRazorpayOrderRequest;
import com.smartlibrary.backend.dto.PaymentTransactionResponse;
import com.smartlibrary.backend.dto.RazorpayOrderResponse;
import com.smartlibrary.backend.dto.VerifyRazorpayPaymentRequest;
import com.smartlibrary.backend.dto.WebhookAckResponse;
import com.smartlibrary.backend.service.OnlinePaymentService;
import com.smartlibrary.backend.service.RazorpayWebhookIngestionService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for Razorpay online fine payment order creation, verification, and webhook ingestion.
 */
@RestController
@RequestMapping("/api/payments/razorpay")
public class PaymentController {

    private final OnlinePaymentService onlinePaymentService;
    private final RazorpayWebhookIngestionService webhookIngestionService;

    public PaymentController(
            OnlinePaymentService onlinePaymentService,
            RazorpayWebhookIngestionService webhookIngestionService
    ) {
        this.onlinePaymentService = onlinePaymentService;
        this.webhookIngestionService = webhookIngestionService;
    }

    @PostMapping("/order")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<RazorpayOrderResponse> createOrder(
            @Valid @RequestBody CreateRazorpayOrderRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                onlinePaymentService.createRazorpayOrder(request.borrowingId(), authentication.getName())
        );
    }

    @PostMapping("/verify")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<PaymentTransactionResponse> verifyPayment(
            @Valid @RequestBody VerifyRazorpayPaymentRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                onlinePaymentService.verifyRazorpayPayment(request, authentication.getName())
        );
    }

    @PostMapping("/webhook")
    public ResponseEntity<WebhookAckResponse> receiveWebhook(
            @RequestBody(required = false) byte[] rawPayload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature,
            @RequestHeader(value = "X-Razorpay-Event-Id", required = false) String eventId
    ) {
        return ResponseEntity.ok(
                webhookIngestionService.ingestWebhook(rawPayload, signature, eventId)
        );
    }
}
