package com.smartlibrary.backend.exception;

/**
 * Thrown when a borrowing operation violates domain validation rules.
 */
public class InvalidBorrowingOperationException extends RuntimeException {

    public InvalidBorrowingOperationException(String message) {
        super(message);
    }
}
