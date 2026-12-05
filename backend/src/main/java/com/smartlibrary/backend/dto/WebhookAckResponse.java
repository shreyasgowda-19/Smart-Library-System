package com.smartlibrary.backend.dto;

/**
 * Minimal acknowledgement returned to Razorpay webhook deliveries after durable inbox persistence.
 */
public record WebhookAckResponse(
        String eventId,
        boolean duplicate,
        String status
) {
}
