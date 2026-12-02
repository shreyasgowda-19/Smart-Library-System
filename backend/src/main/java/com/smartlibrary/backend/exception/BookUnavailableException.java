package com.smartlibrary.backend.exception;

/**
 * Thrown when attempting to issue a book that has no available copies.
 */
public class BookUnavailableException extends RuntimeException {

    public BookUnavailableException(String message) {
        super(message);
    }
}
