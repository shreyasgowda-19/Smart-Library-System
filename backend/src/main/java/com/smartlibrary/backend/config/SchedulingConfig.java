package com.smartlibrary.backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables scheduled background tasks for reminder and overdue notifications.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
