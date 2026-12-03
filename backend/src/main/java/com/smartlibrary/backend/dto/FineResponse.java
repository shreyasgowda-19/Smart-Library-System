package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.entity.FinePaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Public response payload for borrowing fine details.
 */
public record FineResponse(
        Long borrowingId,
        Long studentId,
        String studentName,
        String studentEmail,
        Long bookId,
        String bookTitle,
        String bookIsbn,
        LocalDate issueDate,
        LocalDate dueDate,
        LocalDate returnDate,
        long overdueDays,
        BigDecimal fineAmount,
        FinePaymentStatus paymentStatus,
        Instant fineCalculatedAt,
        LocalDate returnRequestDate,
        Instant returnRequestedAt,
        Instant returnApprovedAt,
        BorrowingStatus borrowingStatus
) {

    public FineResponse(
            Long borrowingId,
            Long studentId,
            String studentName,
            String studentEmail,
            Long bookId,
            String bookTitle,
            String bookIsbn,
            LocalDate issueDate,
            LocalDate dueDate,
            LocalDate returnDate,
            long overdueDays,
            BigDecimal fineAmount,
            FinePaymentStatus paymentStatus,
            Instant fineCalculatedAt
    ) {
        this(
                borrowingId,
                studentId,
                studentName,
                studentEmail,
                bookId,
                bookTitle,
                bookIsbn,
                issueDate,
                dueDate,
                returnDate,
                overdueDays,
                fineAmount,
                paymentStatus,
                fineCalculatedAt,
                null,
                null,
                null,
                null
        );
    }

    public static FineResponse from(Borrowing borrowing, LocalDate today) {
        LocalDate effectiveEnd = borrowing.getReturnDate() != null
                ? borrowing.getReturnDate()
                : (borrowing.getReturnRequestDate() != null ? borrowing.getReturnRequestDate() : today);
        long overdueDays = effectiveEnd.isAfter(borrowing.getDueDate())
                ? ChronoUnit.DAYS.between(borrowing.getDueDate(), effectiveEnd)
                : 0L;

        return new FineResponse(
                borrowing.getId(),
                borrowing.getStudent().getId(),
                borrowing.getStudent().getFullName(),
                borrowing.getStudent().getEmail(),
                borrowing.getBook().getId(),
                borrowing.getBook().getTitle(),
                borrowing.getBook().getIsbn(),
                borrowing.getIssueDate(),
                borrowing.getDueDate(),
                borrowing.getReturnDate(),
                overdueDays,
                borrowing.getFineAmount(),
                borrowing.getFinePaymentStatus(),
                borrowing.getFineCalculatedAt(),
                borrowing.getReturnRequestDate(),
                borrowing.getReturnRequestedAt(),
                borrowing.getReturnApprovedAt(),
                borrowing.getStatus()
        );
    }
}
