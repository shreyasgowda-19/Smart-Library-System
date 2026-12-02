package com.smartlibrary.backend.exception;

/**
 * Thrown when a reservation operation violates lifecycle or validation rules.
 */
public class InvalidReservationOperationException extends RuntimeException {

    public InvalidReservationOperationException(String message) {
        super(message);
    }
}
