package com.smartlibrary.backend.dto;

/**
 * Summary of an email notification dispatch run.
 */
public record NotificationRunResponse(
        boolean smtpConfigured,
        int dueSoonRemindersSent,
        int overdueNoticesSent,
        int skippedCount
) {
}
