package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.BorrowingStatus;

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
        Instant updatedAt
) {

    public static BorrowingResponse from(Borrowing borrowing, LocalDate today) {
        BorrowingStatus effectiveStatus = borrowing.getStatus();
        if (effectiveStatus == BorrowingStatus.ISSUED
                && borrowing.getReturnDate() == null
                && borrowing.getDueDate() != null
                && borrowing.getDueDate().isBefore(today)) {
            effectiveStatus = BorrowingStatus.OVERDUE;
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
                borrowing.getUpdatedAt()
        );
    }
}
