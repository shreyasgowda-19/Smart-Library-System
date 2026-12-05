package com.smartlibrary.backend.entity;

/**
 * Investigation workflow state for an anomalous payment requiring admin review.
 */
public enum ReconciliationStatus {
    OPEN,
    UNDER_REVIEW,
    MANUALLY_REPORTED_REFUND,
    RESOLVED_NO_ACTION
}
