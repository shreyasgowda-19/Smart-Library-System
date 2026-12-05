package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.PaymentProvider;
import com.smartlibrary.backend.entity.PaymentTransaction;
import com.smartlibrary.backend.entity.PaymentTransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Public summary payload representing a fine payment transaction attempt.
 */
public record PaymentTransactionResponse(
        Long id,
        Long borrowingId,
        Long studentId,
        String studentName,
        String bookTitle,
        PaymentProvider provider,
        String razorpayOrderId,
        String razorpayPaymentId,
        long amountPaise,
        BigDecimal amountInr,
        String currency,
        String paymentMethod,
        PaymentTransactionStatus status,
        String failureReason,
        Instant verifiedAt,
        Instant createdAt
) {

    public static PaymentTransactionResponse from(PaymentTransaction transaction) {
        return new PaymentTransactionResponse(
                transaction.getId(),
                transaction.getBorrowing().getId(),
                transaction.getStudent().getId(),
                transaction.getStudent().getFullName(),
                transaction.getBorrowing().getBook().getTitle(),
                transaction.getProvider(),
                transaction.getRazorpayOrderId(),
                transaction.getRazorpayPaymentId(),
                transaction.getAmountPaise() != null ? transaction.getAmountPaise() : 0L,
                transaction.getAmountInr(),
                transaction.getCurrency(),
                transaction.getPaymentMethod(),
                transaction.getStatus(),
                transaction.getFailureReason(),
                transaction.getVerifiedAt(),
                transaction.getCreatedAt()
        );
    }
}
