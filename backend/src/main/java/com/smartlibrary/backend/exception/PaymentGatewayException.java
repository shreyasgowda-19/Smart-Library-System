package com.smartlibrary.backend.exception;

/**
 * Thrown when communication with the Razorpay gateway fails or returns an invalid payload.
 */
public class PaymentGatewayException extends RuntimeException {

    public PaymentGatewayException(String message) {
        super(message);
    }
}
