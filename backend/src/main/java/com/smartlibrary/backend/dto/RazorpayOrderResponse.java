package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.PaymentTransactionStatus;

import java.math.BigDecimal;

/**
 * Safe Razorpay checkout initialization response containing only public order and merchant key metadata.
 */
public record RazorpayOrderResponse(
        Long transactionId,
        Long borrowingId,
        String razorpayOrderId,
        String keyId,
        long amountPaise,
        BigDecimal amountInr,
        String currency,
        String studentName,
        String studentEmail,
        String bookTitle,
        PaymentTransactionStatus status
) {
}
