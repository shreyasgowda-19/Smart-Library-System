package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.HealthResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Service providing application health status details.
 */
@Service
public class HealthService {

    private final String applicationName;

    public HealthService(@Value("${spring.application.name:smart-library-backend}") String applicationName) {
        this.applicationName = applicationName;
    }

    public HealthResponse getHealthStatus() {
        return new HealthResponse(
                "UP",
                applicationName,
                Instant.now()
        );
    }
}
