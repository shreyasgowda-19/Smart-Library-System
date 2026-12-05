package com.smartlibrary.backend.entity;

/**
 * Categorized reason why an externally captured payment could not settle a borrowing automatically.
 */
public enum ReconciliationReasonCode {
    CANCELLED_ORDER_CAPTURED,
    DUPLICATE_PAYMENT_ON_ORDER,
    ALREADY_PAID_BORROWING,
    OFFLINE_CASH_CONFLICT,
    INELIGIBLE_BORROWING_STATUS,
    AMOUNT_MISMATCH,
    CURRENCY_MISMATCH,
    UNKNOWN_ORDER,
    GATEWAY_STATE_CONFLICT
}
