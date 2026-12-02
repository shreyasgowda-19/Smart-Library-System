package com.smartlibrary.backend.dto;

import java.time.Instant;

/**
 * Response payload for the backend health-check endpoint.
 */
public record HealthResponse(
        String status,
        String application,
        Instant timestamp
) {
}
