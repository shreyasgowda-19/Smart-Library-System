package com.smartlibrary.backend.entity;

/**
 * Processing lifecycle state of a durably ingested Razorpay webhook event.
 */
public enum WebhookEventStatus {
    RECEIVED,
    PROCESSING,
    PROCESSED,
    IGNORED,
    RECONCILIATION_REQUIRED,
    RETRYABLE_FAILURE
}
