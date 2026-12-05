package com.smartlibrary.backend.exception;

/**
 * Thrown when attempting to register a duplicate student USN.
 */
public class DuplicateUsnException extends RuntimeException {

    public DuplicateUsnException(String message) {
        super(message);
    }
}
