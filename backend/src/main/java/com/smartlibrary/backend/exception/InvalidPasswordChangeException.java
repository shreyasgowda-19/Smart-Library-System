package com.smartlibrary.backend.exception;

/**
 * Thrown when a self-service password change request fails verification or password policy checks.
 */
public class InvalidPasswordChangeException extends RuntimeException {

    public InvalidPasswordChangeException(String message) {
        super(message);
    }
}
