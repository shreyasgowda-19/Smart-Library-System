package com.smartlibrary.backend.entity;

/**
 * Payment channel used to settle an overdue borrowing fine.
 */
public enum PaymentProvider {
    RAZORPAY,
    OFFLINE_CASH
}
