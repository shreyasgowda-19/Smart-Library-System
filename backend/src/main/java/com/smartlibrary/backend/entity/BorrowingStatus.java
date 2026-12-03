package com.smartlibrary.backend.entity;

/**
 * Lifecycle status of a book borrowing record.
 */
public enum BorrowingStatus {
    ISSUED,
    RETURN_REQUESTED,
    RETURNED,
    OVERDUE
}
