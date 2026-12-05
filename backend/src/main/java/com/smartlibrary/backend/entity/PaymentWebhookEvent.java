package com.smartlibrary.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * Durable webhook inbox entry storing minimal gateway identifiers and fenced worker lease metadata.
 */
@Entity
@Table(
        name = "payment_webhook_events",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_webhook_events_event_id", columnNames = "event_id"),
                @UniqueConstraint(name = "uq_webhook_events_payload_digest", columnNames = "payload_digest")
        },
        indexes = {
                @Index(name = "idx_webhook_events_status_retry", columnList = "status, next_retry_at, received_at"),
                @Index(name = "idx_webhook_events_status_lease", columnList = "status, locked_at"),
                @Index(name = "idx_webhook_events_order_id", columnList = "razorpay_order_id"),
                @Index(name = "idx_webhook_events_payment_id", columnList = "razorpay_payment_id")
        }
)
public class PaymentWebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, length = 100)
    private String eventId;

    @Column(name = "payload_digest", length = 64)
    private String payloadDigest;

    @Column(name = "event_type", nullable = false, length = 60)
    private String eventType;

    @Column(name = "razorpay_order_id", length = 100)
    private String razorpayOrderId;

    @Column(name = "razorpay_payment_id", length = 100)
    private String razorpayPaymentId;

    @Column(name = "payload_amount_paise")
    private Long payloadAmountPaise;

    @Column(name = "payload_currency", length = 10)
    private String payloadCurrency;

    @Column(name = "payload_method", length = 50)
    private String payloadMethod;

    @Column(name = "payload_error_code", length = 100)
    private String payloadErrorCode;

    @Column(name = "sanitized_error_reason", length = 500)
    private String sanitizedErrorReason;

    @Column(name = "event_occurred_at")
    private Instant eventOccurredAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private WebhookEventStatus status = WebhookEventStatus.RECEIVED;

    @Column(name = "attempt_count", nullable = false)
    private Integer attemptCount = 0;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "lease_version", nullable = false)
    private Long leaseVersion = 0L;

    @Column(name = "claim_token", length = 64)
    private String claimToken;

    @Column(name = "locked_by", length = 100)
    private String lockedBy;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public PaymentWebhookEvent() {
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (this.receivedAt == null) {
            this.receivedAt = now;
        }
        this.updatedAt = now;
        if (this.status == null) {
            this.status = WebhookEventStatus.RECEIVED;
        }
        if (this.attemptCount == null) {
            this.attemptCount = 0;
        }
        if (this.leaseVersion == null) {
            this.leaseVersion = 0L;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public String getPayloadDigest() {
        return payloadDigest;
    }

    public void setPayloadDigest(String payloadDigest) {
        this.payloadDigest = payloadDigest;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getRazorpayOrderId() {
        return razorpayOrderId;
    }

    public void setRazorpayOrderId(String razorpayOrderId) {
        this.razorpayOrderId = razorpayOrderId;
    }

    public String getRazorpayPaymentId() {
        return razorpayPaymentId;
    }

    public void setRazorpayPaymentId(String razorpayPaymentId) {
        this.razorpayPaymentId = razorpayPaymentId;
    }

    public Long getPayloadAmountPaise() {
        return payloadAmountPaise;
    }

    public void setPayloadAmountPaise(Long payloadAmountPaise) {
        this.payloadAmountPaise = payloadAmountPaise;
    }

    public String getPayloadCurrency() {
        return payloadCurrency;
    }

    public void setPayloadCurrency(String payloadCurrency) {
        this.payloadCurrency = payloadCurrency;
    }

    public String getPayloadMethod() {
        return payloadMethod;
    }

    public void setPayloadMethod(String payloadMethod) {
        this.payloadMethod = payloadMethod;
    }

    public String getPayloadErrorCode() {
        return payloadErrorCode;
    }

    public void setPayloadErrorCode(String payloadErrorCode) {
        this.payloadErrorCode = payloadErrorCode;
    }

    public String getSanitizedErrorReason() {
        return sanitizedErrorReason;
    }

    public void setSanitizedErrorReason(String sanitizedErrorReason) {
        this.sanitizedErrorReason = sanitizedErrorReason;
    }

    public Instant getEventOccurredAt() {
        return eventOccurredAt;
    }

    public void setEventOccurredAt(Instant eventOccurredAt) {
        this.eventOccurredAt = eventOccurredAt;
    }

    public WebhookEventStatus getStatus() {
        return status;
    }

    public void setStatus(WebhookEventStatus status) {
        this.status = status;
    }

    public Integer getAttemptCount() {
        return attemptCount;
    }

    public void setAttemptCount(Integer attemptCount) {
        this.attemptCount = attemptCount;
    }

    public Instant getNextRetryAt() {
        return nextRetryAt;
    }

    public void setNextRetryAt(Instant nextRetryAt) {
        this.nextRetryAt = nextRetryAt;
    }

    public Long getLeaseVersion() {
        return leaseVersion;
    }

    public void setLeaseVersion(Long leaseVersion) {
        this.leaseVersion = leaseVersion;
    }

    public String getClaimToken() {
        return claimToken;
    }

    public void setClaimToken(String claimToken) {
        this.claimToken = claimToken;
    }

    public String getLockedBy() {
        return lockedBy;
    }

    public void setLockedBy(String lockedBy) {
        this.lockedBy = lockedBy;
    }

    public Instant getLockedAt() {
        return lockedAt;
    }

    public void setLockedAt(Instant lockedAt) {
        this.lockedAt = lockedAt;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(Instant receivedAt) {
        this.receivedAt = receivedAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public void setProcessedAt(Instant processedAt) {
        this.processedAt = processedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
