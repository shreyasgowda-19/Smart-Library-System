package com.smartlibrary.backend.exception;

/**
 * Thrown when Razorpay gateway configuration is missing or violates Test Mode rules.
 */
public class PaymentConfigurationException extends RuntimeException {

    public PaymentConfigurationException(String message) {
        super(message);
    }
}
