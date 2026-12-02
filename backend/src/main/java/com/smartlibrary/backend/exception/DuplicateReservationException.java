package com.smartlibrary.backend.exception;

/**
 * Thrown when a student already has an active pending reservation for the same book.
 */
public class DuplicateReservationException extends RuntimeException {

    public DuplicateReservationException(String message) {
        super(message);
    }
}
