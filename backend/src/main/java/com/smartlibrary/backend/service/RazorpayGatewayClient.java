package com.smartlibrary.backend.service;

/**
 * Abstraction for server-to-server communication with Razorpay REST APIs.
 */
public interface RazorpayGatewayClient {

    RazorpayGatewayOrder createOrder(
            long amountPaise,
            String currency,
            String receipt,
            Long borrowingId,
            Long studentId
    );

    RazorpayGatewayPayment fetchPayment(String razorpayPaymentId);

    record RazorpayGatewayOrder(
            String id,
            Long amountPaise,
            String currency,
            String receipt,
            String status
    ) {
    }

    record RazorpayGatewayPayment(
            String id,
            String orderId,
            Long amountPaise,
            String currency,
            String status,
            String method
    ) {
    }
}
