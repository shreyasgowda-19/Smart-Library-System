package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.entity.FinePaymentStatus;
import com.smartlibrary.backend.service.FineCalculator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Public response payload for a borrowing record.
 */
public record BorrowingResponse(
        Long id,
        Long bookId,
        String bookTitle,
        String bookIsbn,
        Long studentId,
        String studentName,
        String studentEmail,
        Long issuedById,
        String issuedByName,
        LocalDate issueDate,
        LocalDate dueDate,
        LocalDate returnDate,
        BorrowingStatus status,
        Instant createdAt,
        Instant updatedAt,
        LocalDate returnRequestDate,
        Instant returnRequestedAt,
        Instant returnApprovedAt,
        Long returnApprovedById,
        String returnApprovedByName,
        long overdueDays,
        BigDecimal fineAmount,
        FinePaymentStatus finePaymentStatus
) {

    public BorrowingResponse(
            Long id,
            Long bookId,
            String bookTitle,
            String bookIsbn,
            Long studentId,
            String studentName,
            String studentEmail,
            Long issuedById,
            String issuedByName,
            LocalDate issueDate,
            LocalDate dueDate,
            LocalDate returnDate,
            BorrowingStatus status,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(
                id,
                bookId,
                bookTitle,
                bookIsbn,
                studentId,
                studentName,
                studentEmail,
                issuedById,
                issuedByName,
                issueDate,
                dueDate,
                returnDate,
                status,
                createdAt,
                updatedAt,
                null,
                null,
                null,
                null,
                null,
                0L,
                BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                FinePaymentStatus.NONE
        );
    }

    public static BorrowingResponse from(Borrowing borrowing, LocalDate today) {
        return from(borrowing, today, FineCalculator.DEFAULT_DAILY_RATE);
    }

    public static BorrowingResponse from(Borrowing borrowing, LocalDate today, BigDecimal dailyFineRate) {
        BorrowingStatus effectiveStatus = borrowing.getStatus();
        if (effectiveStatus == BorrowingStatus.ISSUED
                && borrowing.getReturnDate() == null
                && borrowing.getDueDate() != null
                && borrowing.getDueDate().isBefore(today)) {
            effectiveStatus = BorrowingStatus.OVERDUE;
        }

        LocalDate effectiveEnd = borrowing.getReturnDate() != null
                ? borrowing.getReturnDate()
                : (borrowing.getReturnRequestDate() != null ? borrowing.getReturnRequestDate() : today);
        long overdueDays = FineCalculator.calculateOverdueDays(borrowing.getDueDate(), effectiveEnd);

        BigDecimal fineAmount = borrowing.getFineAmount() != null
                ? borrowing.getFineAmount().setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        FinePaymentStatus finePaymentStatus = borrowing.getFinePaymentStatus() != null
                ? borrowing.getFinePaymentStatus()
                : FinePaymentStatus.NONE;

        if (borrowing.getFinePaymentStatus() != FinePaymentStatus.PAID
                && borrowing.getFineCalculatedAt() == null
                && borrowing.getReturnDate() == null
                && borrowing.getReturnRequestDate() == null
                && overdueDays > 0) {
            fineAmount = FineCalculator.normalizeDailyRate(dailyFineRate)
                    .multiply(BigDecimal.valueOf(overdueDays))
                    .setScale(2, RoundingMode.HALF_UP);
            finePaymentStatus = FinePaymentStatus.UNPAID;
        }

        return new BorrowingResponse(
                borrowing.getId(),
                borrowing.getBook().getId(),
                borrowing.getBook().getTitle(),
                borrowing.getBook().getIsbn(),
                borrowing.getStudent().getId(),
                borrowing.getStudent().getFullName(),
                borrowing.getStudent().getEmail(),
                borrowing.getIssuedBy().getId(),
                borrowing.getIssuedBy().getFullName(),
                borrowing.getIssueDate(),
                borrowing.getDueDate(),
                borrowing.getReturnDate(),
                effectiveStatus,
                borrowing.getCreatedAt(),
                borrowing.getUpdatedAt(),
                borrowing.getReturnRequestDate(),
                borrowing.getReturnRequestedAt(),
                borrowing.getReturnApprovedAt(),
                borrowing.getReturnApprovedBy() != null ? borrowing.getReturnApprovedBy().getId() : null,
                borrowing.getReturnApprovedBy() != null ? borrowing.getReturnApprovedBy().getFullName() : null,
                overdueDays,
                fineAmount,
                finePaymentStatus
        );
    }
}
