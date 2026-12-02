package com.smartlibrary.backend.exception;

/**
 * Thrown when a book request violates business rules such as invalid copy counts or empty search queries.
 */
public class InvalidBookOperationException extends RuntimeException {

    public InvalidBookOperationException(String message) {
        super(message);
    }
}
