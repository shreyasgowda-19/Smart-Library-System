package com.smartlibrary.backend.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/**
 * Request payload for issuing a book to a student.
 */
public record IssueBookRequest(
        @NotNull(message = "Book ID is required")
        Long bookId,

        @NotNull(message = "Student ID is required")
        Long studentId,

        LocalDate dueDate
) {
    public IssueBookRequest(Long bookId, Long studentId) {
        this(bookId, studentId, null);
    }
}
