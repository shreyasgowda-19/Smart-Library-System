package com.smartlibrary.backend.exception;

/**
 * Thrown when Razorpay client signature or gateway verification checks fail.
 */
public class InvalidPaymentVerificationException extends RuntimeException {

    public InvalidPaymentVerificationException(String message) {
        super(message);
    }
}
