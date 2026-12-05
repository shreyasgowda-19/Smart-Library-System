package com.smartlibrary.backend.entity;

/**
 * Lifecycle state of a payment transaction attempt.
 */
public enum PaymentTransactionStatus {
    CREATED,
    CAPTURED,
    FAILED,
    CANCELLED
}
