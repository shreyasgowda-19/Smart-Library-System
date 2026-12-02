package com.smartlibrary.backend.dto;

/**
 * Response payload returned when a reservation is fulfilled by issuing the reserved book.
 */
public record FulfillReservationResponse(
        ReservationResponse reservation,
        BorrowingResponse borrowing
) {
}
