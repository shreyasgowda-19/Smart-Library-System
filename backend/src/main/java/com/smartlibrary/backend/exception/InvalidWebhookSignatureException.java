package com.smartlibrary.backend.exception;

/**
 * Thrown when an incoming Razorpay webhook signature is missing or invalid.
 */
public class InvalidWebhookSignatureException extends RuntimeException {

    public InvalidWebhookSignatureException(String message) {
        super(message);
    }
}
