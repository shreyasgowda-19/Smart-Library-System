package com.smartlibrary.backend.entity;

/**
 * Monotonic outcome state for an individual Razorpay payment attempt on an order.
 */
public enum PaymentAttemptStatus {
    FAILED,
    CAPTURED,
    RECONCILIATION_REQUIRED
}
