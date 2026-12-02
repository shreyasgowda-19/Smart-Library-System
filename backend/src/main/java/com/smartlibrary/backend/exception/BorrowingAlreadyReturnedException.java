package com.smartlibrary.backend.exception;

/**
 * Thrown when attempting to return a borrowing record that has already been returned.
 */
public class BorrowingAlreadyReturnedException extends RuntimeException {

    public BorrowingAlreadyReturnedException(String message) {
        super(message);
    }
}
