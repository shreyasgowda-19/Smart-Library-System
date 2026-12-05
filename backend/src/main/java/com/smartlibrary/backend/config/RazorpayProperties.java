package com.smartlibrary.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Backend-only Razorpay configuration properties bound from environment variables.
 */
@Component
@ConfigurationProperties(prefix = "app.payments.razorpay")
public class RazorpayProperties {

    public static final long WORST_CASE_GATEWAY_CALL_SECONDS = 25L;
    public static final long LEASE_SAFETY_MULTIPLIER = 2L;

    private String keyId = "";
    private String keySecret = "";
    private String webhookSecret = "";
    private String apiBaseUrl = "https://api.razorpay.com/v1";
    private boolean testModeOnly = true;
    private int webhookMaxPayloadBytes = 65_536;
    private int webhookWorkerBatchSize = 5;
    private int webhookWorkerMaxAttempts = 10;
    private long webhookLeaseTimeoutSeconds = 300;
    private long webhookRetentionDays = 30;
    private long webhookPollIntervalMs = 5_000;
    private String webhookWorkerId = "";

    public String getKeyId() {
        return keyId;
    }

    public void setKeyId(String keyId) {
        this.keyId = keyId != null ? keyId.trim() : "";
    }

    public String getKeySecret() {
        return keySecret;
    }

    public void setKeySecret(String keySecret) {
        this.keySecret = keySecret != null ? keySecret.trim() : "";
    }

    public String getApiBaseUrl() {
        return apiBaseUrl;
    }

    public void setApiBaseUrl(String apiBaseUrl) {
        this.apiBaseUrl = (apiBaseUrl != null && !apiBaseUrl.trim().isEmpty())
                ? apiBaseUrl.trim()
                : "https://api.razorpay.com/v1";
    }

    public boolean isTestModeOnly() {
        return testModeOnly;
    }

    public void setTestModeOnly(boolean testModeOnly) {
        this.testModeOnly = testModeOnly;
    }

    public String getWebhookSecret() {
        return webhookSecret;
    }

    public void setWebhookSecret(String webhookSecret) {
        this.webhookSecret = webhookSecret != null ? webhookSecret.trim() : "";
    }

    public int getWebhookMaxPayloadBytes() {
        return webhookMaxPayloadBytes;
    }

    public void setWebhookMaxPayloadBytes(int webhookMaxPayloadBytes) {
        this.webhookMaxPayloadBytes = webhookMaxPayloadBytes > 0 ? webhookMaxPayloadBytes : 65_536;
    }

    public int getWebhookWorkerBatchSize() {
        return webhookWorkerBatchSize;
    }

    public void setWebhookWorkerBatchSize(int webhookWorkerBatchSize) {
        this.webhookWorkerBatchSize = webhookWorkerBatchSize > 0 ? webhookWorkerBatchSize : 5;
    }

    public int resolveEffectiveWorkerBatchSize() {
        long safePerEventBudgetSeconds = WORST_CASE_GATEWAY_CALL_SECONDS * LEASE_SAFETY_MULTIPLIER;
        int maxSafeBatch = (int) Math.max(1L, webhookLeaseTimeoutSeconds / safePerEventBudgetSeconds);
        return Math.min(Math.max(1, webhookWorkerBatchSize), maxSafeBatch);
    }

    public boolean isWorkerLeaseMarginAdequate() {
        long worstCaseBatchSeconds = (long) Math.max(1, resolveEffectiveWorkerBatchSize()) * WORST_CASE_GATEWAY_CALL_SECONDS;
        return webhookLeaseTimeoutSeconds >= worstCaseBatchSeconds * LEASE_SAFETY_MULTIPLIER;
    }

    public int getWebhookWorkerMaxAttempts() {
        return webhookWorkerMaxAttempts;
    }

    public void setWebhookWorkerMaxAttempts(int webhookWorkerMaxAttempts) {
        this.webhookWorkerMaxAttempts = webhookWorkerMaxAttempts > 0 ? webhookWorkerMaxAttempts : 10;
    }

    public long getWebhookLeaseTimeoutSeconds() {
        return webhookLeaseTimeoutSeconds;
    }

    public void setWebhookLeaseTimeoutSeconds(long webhookLeaseTimeoutSeconds) {
        this.webhookLeaseTimeoutSeconds = webhookLeaseTimeoutSeconds > 0 ? webhookLeaseTimeoutSeconds : 300;
    }

    public long getWebhookRetentionDays() {
        return webhookRetentionDays;
    }

    public void setWebhookRetentionDays(long webhookRetentionDays) {
        this.webhookRetentionDays = webhookRetentionDays > 0 ? webhookRetentionDays : 30;
    }

    public long getWebhookPollIntervalMs() {
        return webhookPollIntervalMs;
    }

    public void setWebhookPollIntervalMs(long webhookPollIntervalMs) {
        this.webhookPollIntervalMs = webhookPollIntervalMs > 0 ? webhookPollIntervalMs : 5_000;
    }

    public String getWebhookWorkerId() {
        return webhookWorkerId;
    }

    public void setWebhookWorkerId(String webhookWorkerId) {
        this.webhookWorkerId = webhookWorkerId != null ? webhookWorkerId.trim() : "";
    }

    public boolean isConfigured() {
        return !keyId.isEmpty() && !keySecret.isEmpty();
    }

    public boolean isWebhookConfigured() {
        return !webhookSecret.isEmpty();
    }

    public boolean isTestKey() {
        return keyId.startsWith("rzp_test_");
    }
}
