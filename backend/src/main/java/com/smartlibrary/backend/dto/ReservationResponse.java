package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.Reservation;
import com.smartlibrary.backend.entity.ReservationStatus;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Public response payload for a book reservation.
 */
public record ReservationResponse(
        Long id,
        Long bookId,
        String bookTitle,
        String bookIsbn,
        Long studentId,
        String studentName,
        String studentEmail,
        LocalDate reservationDate,
        LocalDate expiryDate,
        ReservationStatus status,
        Instant createdAt,
        Instant updatedAt
) {

    public static ReservationResponse from(Reservation reservation) {
        return new ReservationResponse(
                reservation.getId(),
                reservation.getBook().getId(),
                reservation.getBook().getTitle(),
                reservation.getBook().getIsbn(),
                reservation.getStudent().getId(),
                reservation.getStudent().getFullName(),
                reservation.getStudent().getEmail(),
                reservation.getReservationDate(),
                reservation.getExpiryDate(),
                reservation.getStatus(),
                reservation.getCreatedAt(),
                reservation.getUpdatedAt()
        );
    }
}
