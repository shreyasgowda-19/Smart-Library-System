package com.smartlibrary.backend.repository;

import com.smartlibrary.backend.entity.PaymentWebhookEvent;
import com.smartlibrary.backend.entity.WebhookEventStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link PaymentWebhookEvent} durable inbox records.
 */
public interface PaymentWebhookEventRepository extends JpaRepository<PaymentWebhookEvent, Long> {

    Optional<PaymentWebhookEvent> findByEventId(String eventId);

    Optional<PaymentWebhookEvent> findByPayloadDigest(String payloadDigest);

    @Modifying
    @Query(
            value = """
                    INSERT INTO payment_webhook_events (
                        event_id,
                        payload_digest,
                        event_type,
                        razorpay_order_id,
                        razorpay_payment_id,
                        payload_amount_paise,
                        payload_currency,
                        payload_method,
                        payload_error_code,
                        sanitized_error_reason,
                        event_occurred_at,
                        status,
                        attempt_count,
                        lease_version,
                        received_at,
                        updated_at
                    )
                    VALUES (
                        :eventId,
                        :payloadDigest,
                        :eventType,
                        :razorpayOrderId,
                        :razorpayPaymentId,
                        :payloadAmountPaise,
                        :payloadCurrency,
                        :payloadMethod,
                        :payloadErrorCode,
                        :sanitizedErrorReason,
                        :eventOccurredAt,
                        'RECEIVED',
                        0,
                        0,
                        :now,
                        :now
                    )
                    ON CONFLICT DO NOTHING
                    """,
            nativeQuery = true
    )
    int insertIfAbsent(
            @Param("eventId") String eventId,
            @Param("payloadDigest") String payloadDigest,
            @Param("eventType") String eventType,
            @Param("razorpayOrderId") String razorpayOrderId,
            @Param("razorpayPaymentId") String razorpayPaymentId,
            @Param("payloadAmountPaise") Long payloadAmountPaise,
            @Param("payloadCurrency") String payloadCurrency,
            @Param("payloadMethod") String payloadMethod,
            @Param("payloadErrorCode") String payloadErrorCode,
            @Param("sanitizedErrorReason") String sanitizedErrorReason,
            @Param("eventOccurredAt") Instant eventOccurredAt,
            @Param("now") Instant now
    );

    @Query(
            value = """
                    SELECT id
                    FROM payment_webhook_events
                    WHERE status = 'RECEIVED'
                       OR (status = 'RETRYABLE_FAILURE' AND (next_retry_at IS NULL OR next_retry_at <= NOW()))
                    ORDER BY received_at ASC, id ASC
                    FOR UPDATE SKIP LOCKED
                    LIMIT :batchSize
                    """,
            nativeQuery = true
    )
    List<Long> lockNextEligibleEventIdsForClaim(
            @Param("batchSize") int batchSize
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE PaymentWebhookEvent e
            SET e.status = com.smartlibrary.backend.entity.WebhookEventStatus.PROCESSING,
                e.leaseVersion = e.leaseVersion + 1L,
                e.claimToken = :claimToken,
                e.lockedBy = :lockedBy,
                e.lockedAt = CURRENT_TIMESTAMP,
                e.updatedAt = CURRENT_TIMESTAMP
            WHERE e.id IN :ids
              AND e.status IN (
                  com.smartlibrary.backend.entity.WebhookEventStatus.RECEIVED,
                  com.smartlibrary.backend.entity.WebhookEventStatus.RETRYABLE_FAILURE
              )
            """)
    int claimEventsByIds(
            @Param("ids") Collection<Long> ids,
            @Param("claimToken") String claimToken,
            @Param("lockedBy") String lockedBy
    );

    List<PaymentWebhookEvent> findByIdInAndClaimTokenOrderByReceivedAtAscIdAsc(
            Collection<Long> ids,
            String claimToken
    );

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            UPDATE PaymentWebhookEvent e
            SET e.status = :status,
                e.attemptCount = :attemptCount,
                e.nextRetryAt = :nextRetryAt,
                e.lastError = :lastError,
                e.claimToken = NULL,
                e.lockedBy = NULL,
                e.lockedAt = NULL,
                e.processedAt = :processedAt,
                e.updatedAt = :now
            WHERE e.id = :id
              AND e.status = com.smartlibrary.backend.entity.WebhookEventStatus.PROCESSING
              AND e.leaseVersion = :expectedLeaseVersion
              AND e.claimToken = :claimToken
            """)
    int finalizeWithLeaseCheck(
            @Param("id") Long id,
            @Param("expectedLeaseVersion") Long expectedLeaseVersion,
            @Param("claimToken") String claimToken,
            @Param("status") WebhookEventStatus status,
            @Param("attemptCount") Integer attemptCount,
            @Param("nextRetryAt") Instant nextRetryAt,
            @Param("lastError") String lastError,
            @Param("processedAt") Instant processedAt,
            @Param("now") Instant now
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value = """
                    UPDATE payment_webhook_events
                    SET status = 'RETRYABLE_FAILURE',
                        attempt_count = attempt_count + 1,
                        lease_version = lease_version + 1,
                        claim_token = NULL,
                        locked_by = NULL,
                        locked_at = NULL,
                        next_retry_at = NOW(),
                        last_error = :recoveryReason,
                        updated_at = NOW()
                    WHERE status = 'PROCESSING'
                      AND locked_at < (NOW() - (:leaseTimeoutSeconds * INTERVAL '1 second'))
                    """,
            nativeQuery = true
    )
    int recoverStaleProcessingLeases(
            @Param("leaseTimeoutSeconds") long leaseTimeoutSeconds,
            @Param("recoveryReason") String recoveryReason
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            DELETE FROM PaymentWebhookEvent e
            WHERE e.status IN (
                com.smartlibrary.backend.entity.WebhookEventStatus.PROCESSED,
                com.smartlibrary.backend.entity.WebhookEventStatus.IGNORED
            )
              AND e.processedAt IS NOT NULL
              AND e.processedAt < :cutoff
            """)
    int deleteRetentionExpiredEvents(@Param("cutoff") Instant cutoff);
}
