package com.smartlibrary.backend.entity;

/**
 * Types of automated email notifications sent for borrowing records.
 */
public enum NotificationType {
    BORROWING_CONFIRMATION,
    RETURN_CONFIRMATION,
    DUE_SOON_REMINDER,
    DUE_DATE_REMINDER,
    OVERDUE_NOTICE
}
