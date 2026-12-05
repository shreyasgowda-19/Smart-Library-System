package com.smartlibrary.backend.exception;

/**
 * Thrown when an incoming request payload exceeds the configured maximum byte limit.
 */
public class PayloadTooLargeException extends RuntimeException {

    public PayloadTooLargeException(String message) {
        super(message);
    }
}
