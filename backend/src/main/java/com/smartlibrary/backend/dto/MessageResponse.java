package com.smartlibrary.backend.dto;

import java.time.Instant;

/**
 * Simple success response payload without sensitive fields.
 */
public record MessageResponse(
        String message,
        Instant timestamp
) {
}
