package com.smartlibrary.backend.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/**
 * Request payload for creating a book reservation.
 */
public record CreateReservationRequest(
        @NotNull(message = "Book ID is required")
        Long bookId,

        LocalDate expiryDate
) {
    public CreateReservationRequest(Long bookId) {
        this(bookId, null);
    }
}
