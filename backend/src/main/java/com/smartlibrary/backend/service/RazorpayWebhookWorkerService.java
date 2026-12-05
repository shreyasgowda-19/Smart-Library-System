package com.smartlibrary.backend.service;

import com.smartlibrary.backend.config.RazorpayProperties;
import com.smartlibrary.backend.entity.PaymentWebhookEvent;
import com.smartlibrary.backend.exception.PaymentConfigurationException;
import com.smartlibrary.backend.exception.PaymentGatewayException;
import com.smartlibrary.backend.exception.StaleWorkerLeaseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Orchestrates durable webhook batch claiming, out-of-lock Razorpay gateway verification,
 * fenced state finalization, stale lease recovery, and retention cleanup.
 */
@Service
public class RazorpayWebhookWorkerService {

    private static final Logger log = LoggerFactory.getLogger(RazorpayWebhookWorkerService.class);

    private static final String EVENT_PAYMENT_CAPTURED = "payment.captured";
    private static final String EVENT_PAYMENT_FAILED = "payment.failed";

    private final WebhookWorkerTxCoordinator txCoordinator;
    private final RazorpayGatewayClient razorpayGatewayClient;
    private final RazorpayProperties razorpayProperties;
    private final String instanceWorkerId;

    public RazorpayWebhookWorkerService(
            WebhookWorkerTxCoordinator txCoordinator,
            RazorpayGatewayClient razorpayGatewayClient,
            RazorpayProperties razorpayProperties
    ) {
        this.txCoordinator = txCoordinator;
        this.razorpayGatewayClient = razorpayGatewayClient;
        this.razorpayProperties = razorpayProperties;
        String configuredWorkerId = razorpayProperties.getWebhookWorkerId();
        this.instanceWorkerId = (configuredWorkerId != null && !configuredWorkerId.isBlank())
                ? configuredWorkerId
                : "webhook-worker-" + UUID.randomUUID().toString().substring(0, 8);
    }

    public int pollAndProcess() {
        long leaseTimeoutSeconds = razorpayProperties.getWebhookLeaseTimeoutSeconds();
        int recovered = txCoordinator.recoverStaleLeases(leaseTimeoutSeconds);
        if (recovered > 0) {
            log.warn("Recovered {} stale Razorpay webhook leases", recovered);
        }

        int effectiveBatchSize = razorpayProperties.resolveEffectiveWorkerBatchSize();
        List<PaymentWebhookEvent> claimed = txCoordinator.claimNextBatch(
                instanceWorkerId,
                effectiveBatchSize
        );

        for (PaymentWebhookEvent event : claimed) {
            processClaimedEvent(event);
        }

        Instant retentionCutoff = Instant.now().minus(razorpayProperties.getWebhookRetentionDays(), ChronoUnit.DAYS);
        int deleted = txCoordinator.purgeExpiredEvents(retentionCutoff);
        if (deleted > 0) {
            log.info("Purged {} retention-expired Razorpay webhook events", deleted);
        }

        return claimed.size();
    }

    public void processClaimedEvent(PaymentWebhookEvent event) {
        long expectedLeaseVersion = event.getLeaseVersion() != null ? event.getLeaseVersion() : 0L;
        String claimToken = event.getClaimToken();
        int currentAttempts = event.getAttemptCount() != null ? event.getAttemptCount() : 0;
        int nextAttemptCount = currentAttempts + 1;

        try {
            if (currentAttempts >= razorpayProperties.getWebhookWorkerMaxAttempts()) {
                txCoordinator.handleRetryableOrExhaustedFailure(
                        event,
                        expectedLeaseVersion,
                        claimToken,
                        currentAttempts,
                        "Maximum webhook retry attempts reached after stale lease recovery"
                );
                return;
            }

            String eventType = event.getEventType();
            if (EVENT_PAYMENT_FAILED.equalsIgnoreCase(eventType)) {
                txCoordinator.handlePaymentFailed(event, expectedLeaseVersion, claimToken, nextAttemptCount);
                return;
            }

            if (EVENT_PAYMENT_CAPTURED.equalsIgnoreCase(eventType)) {
                String paymentId = event.getRazorpayPaymentId();
                if (paymentId == null || paymentId.isBlank()) {
                    txCoordinator.handlePaymentCaptured(event, null, expectedLeaseVersion, claimToken, nextAttemptCount);
                    return;
                }

                // External Razorpay API call executes outside any database lock/transaction.
                RazorpayGatewayClient.RazorpayGatewayPayment gatewayPayment =
                        razorpayGatewayClient.fetchPayment(paymentId.trim());

                txCoordinator.handlePaymentCaptured(
                        event, gatewayPayment, expectedLeaseVersion, claimToken, nextAttemptCount);
                return;
            }

            txCoordinator.finalizeIgnoredEvent(
                    event,
                    expectedLeaseVersion,
                    claimToken,
                    nextAttemptCount,
                    "Unsupported webhook event type: " + eventType
            );
        } catch (StaleWorkerLeaseException ex) {
            log.warn("Webhook eventId={} lease lost before finalization; transaction rolled back", event.getEventId());
        } catch (PaymentGatewayException | PaymentConfigurationException ex) {
            log.warn("Transient gateway error while processing webhook eventId={}: {}",
                    event.getEventId(), ex.getMessage());
            safelyRecordRetryableFailure(event, expectedLeaseVersion, claimToken, nextAttemptCount, ex.getMessage());
        } catch (RuntimeException ex) {
            log.error("Unexpected error while processing webhook eventId={}", event.getEventId(), ex);
            safelyRecordRetryableFailure(
                    event, expectedLeaseVersion, claimToken, nextAttemptCount, "Unexpected processing error");
        }
    }

    private void safelyRecordRetryableFailure(
            PaymentWebhookEvent event,
            long expectedLeaseVersion,
            String claimToken,
            int attemptCount,
            String failureReason
    ) {
        try {
            txCoordinator.handleRetryableOrExhaustedFailure(
                    event, expectedLeaseVersion, claimToken, attemptCount, failureReason);
        } catch (StaleWorkerLeaseException staleEx) {
            log.warn("Webhook eventId={} lease lost while recording retryable failure", event.getEventId());
        }
    }
}
