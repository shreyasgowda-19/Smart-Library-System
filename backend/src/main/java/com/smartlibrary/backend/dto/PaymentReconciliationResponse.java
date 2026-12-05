package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.PaymentReconciliation;
import com.smartlibrary.backend.entity.ReconciliationReasonCode;
import com.smartlibrary.backend.entity.ReconciliationStatus;
import com.smartlibrary.backend.entity.User;

import java.time.Instant;

/**
 * Admin-facing view of a payment reconciliation case without raw webhook payloads or secrets.
 */
public record PaymentReconciliationResponse(
        Long id,
        Long webhookEventId,
        Long paymentAttemptId,
        Long borrowingId,
        Long paymentTransactionId,
        String razorpayOrderId,
        String razorpayPaymentId,
        Long amountPaise,
        String currency,
        ReconciliationReasonCode reasonCode,
        String description,
        ReconciliationStatus status,
        String resolutionNotes,
        Long resolvedById,
        String resolvedByName,
        String resolvedByEmail,
        Instant resolvedAt,
        Long studentId,
        String studentName,
        String studentEmail,
        String bookTitle,
        Instant createdAt,
        Instant updatedAt
) {

    public static PaymentReconciliationResponse from(PaymentReconciliation reconciliation) {
        Borrowing borrowing = reconciliation.getBorrowing();
        User student = borrowing != null ? borrowing.getStudent() : null;
        User resolvedBy = reconciliation.getResolvedBy();
        return new PaymentReconciliationResponse(
                reconciliation.getId(),
                reconciliation.getWebhookEvent() != null ? reconciliation.getWebhookEvent().getId() : null,
                reconciliation.getPaymentAttempt() != null ? reconciliation.getPaymentAttempt().getId() : null,
                borrowing != null ? borrowing.getId() : null,
                reconciliation.getPaymentTransaction() != null ? reconciliation.getPaymentTransaction().getId() : null,
                reconciliation.getRazorpayOrderId(),
                reconciliation.getRazorpayPaymentId(),
                reconciliation.getAmountPaise(),
                reconciliation.getCurrency(),
                reconciliation.getReasonCode(),
                reconciliation.getDescription(),
                reconciliation.getStatus(),
                reconciliation.getResolutionNotes(),
                resolvedBy != null ? resolvedBy.getId() : null,
                resolvedBy != null ? resolvedBy.getFullName() : null,
                resolvedBy != null ? resolvedBy.getEmail() : null,
                reconciliation.getResolvedAt(),
                student != null ? student.getId() : null,
                student != null ? student.getFullName() : null,
                student != null ? student.getEmail() : null,
                (borrowing != null && borrowing.getBook() != null) ? borrowing.getBook().getTitle() : null,
                reconciliation.getCreatedAt(),
                reconciliation.getUpdatedAt()
        );
    }
}
