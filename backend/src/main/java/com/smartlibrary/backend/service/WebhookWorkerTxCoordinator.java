package com.smartlibrary.backend.service;

import com.smartlibrary.backend.config.RazorpayProperties;
import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.entity.FinePaymentStatus;
import com.smartlibrary.backend.entity.PaymentAttempt;
import com.smartlibrary.backend.entity.PaymentAttemptStatus;
import com.smartlibrary.backend.entity.PaymentProvider;
import com.smartlibrary.backend.entity.PaymentReconciliation;
import com.smartlibrary.backend.entity.PaymentTransaction;
import com.smartlibrary.backend.entity.PaymentTransactionStatus;
import com.smartlibrary.backend.entity.PaymentWebhookEvent;
import com.smartlibrary.backend.entity.ReconciliationReasonCode;
import com.smartlibrary.backend.entity.ReconciliationStatus;
import com.smartlibrary.backend.entity.WebhookEventStatus;
import com.smartlibrary.backend.exception.StaleWorkerLeaseException;
import com.smartlibrary.backend.repository.BorrowingRepository;
import com.smartlibrary.backend.repository.PaymentAttemptRepository;
import com.smartlibrary.backend.repository.PaymentReconciliationRepository;
import com.smartlibrary.backend.repository.PaymentTransactionRepository;
import com.smartlibrary.backend.repository.PaymentWebhookEventRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Isolated short-transaction coordinator for Razorpay webhook claiming, lease recovery,
 * fenced state finalization, payment settlement, and reconciliation creation.
 */
@Component
public class WebhookWorkerTxCoordinator {

    private static final String CURRENCY_INR = "INR";
    private static final int MAX_PAYMENT_METHOD_LENGTH = 50;
    private static final int MAX_REASON_LENGTH = 500;
    private static final String STALE_RECOVERY_REASON = "Recovered expired PROCESSING worker lease";

    private final PaymentWebhookEventRepository paymentWebhookEventRepository;
    private final PaymentAttemptRepository paymentAttemptRepository;
    private final PaymentReconciliationRepository paymentReconciliationRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final BorrowingRepository borrowingRepository;
    private final RazorpayProperties razorpayProperties;

    public WebhookWorkerTxCoordinator(
            PaymentWebhookEventRepository paymentWebhookEventRepository,
            PaymentAttemptRepository paymentAttemptRepository,
            PaymentReconciliationRepository paymentReconciliationRepository,
            PaymentTransactionRepository paymentTransactionRepository,
            BorrowingRepository borrowingRepository,
            RazorpayProperties razorpayProperties
    ) {
        this.paymentWebhookEventRepository = paymentWebhookEventRepository;
        this.paymentAttemptRepository = paymentAttemptRepository;
        this.paymentReconciliationRepository = paymentReconciliationRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.borrowingRepository = borrowingRepository;
        this.razorpayProperties = razorpayProperties;
    }

    @Transactional
    public int recoverStaleLeases(long leaseTimeoutSeconds) {
        return paymentWebhookEventRepository.recoverStaleProcessingLeases(leaseTimeoutSeconds, STALE_RECOVERY_REASON);
    }

    @Transactional
    public List<PaymentWebhookEvent> claimNextBatch(String workerId, int batchSize) {
        List<Long> ids = paymentWebhookEventRepository.lockNextEligibleEventIdsForClaim(batchSize);
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        String claimToken = UUID.randomUUID().toString();
        int claimedCount = paymentWebhookEventRepository.claimEventsByIds(ids, claimToken, workerId);
        if (claimedCount <= 0) {
            return List.of();
        }
        return paymentWebhookEventRepository.findByIdInAndClaimTokenOrderByReceivedAtAscIdAsc(ids, claimToken);
    }

    @Transactional
    public int purgeExpiredEvents(Instant cutoff) {
        return paymentWebhookEventRepository.deleteRetentionExpiredEvents(cutoff);
    }

    @Transactional
    public void handlePaymentFailed(
            PaymentWebhookEvent event,
            long expectedLeaseVersion,
            String claimToken,
            int nextAttemptCount
    ) {
        Instant now = Instant.now();
        String paymentId = trimToNull(event.getRazorpayPaymentId());
        String orderId = trimToNull(event.getRazorpayOrderId());

        if (paymentId == null) {
            finalizeFencedOrThrow(
                    event.getId(), expectedLeaseVersion, claimToken,
                    WebhookEventStatus.IGNORED, nextAttemptCount, null,
                    "payment.failed event missing razorpay_payment_id", now, now
            );
            return;
        }

        // Lock Borrowing -> PaymentTransaction -> PaymentAttempt in deterministic order.
        Borrowing borrowing = lockBorrowingByOrderId(orderId);
        PaymentTransaction tx = orderId != null
                ? paymentTransactionRepository.findByRazorpayOrderIdForUpdate(orderId).orElse(null)
                : null;
        PaymentAttempt attempt = paymentAttemptRepository.findByRazorpayPaymentIdForUpdate(paymentId).orElse(null);

        if (attempt != null && (attempt.getAttemptStatus() == PaymentAttemptStatus.CAPTURED
                || attempt.getAttemptStatus() == PaymentAttemptStatus.RECONCILIATION_REQUIRED)) {
            finalizeFencedOrThrow(
                    event.getId(), expectedLeaseVersion, claimToken,
                    WebhookEventStatus.IGNORED, nextAttemptCount, null,
                    "Ignored late payment.failed event for attempt already in status " + attempt.getAttemptStatus(),
                    now, now
            );
            return;
        }

        if (tx != null
                && tx.getStatus() == PaymentTransactionStatus.CAPTURED
                && paymentId.equals(trimToNull(tx.getRazorpayPaymentId()))) {
            finalizeFencedOrThrow(
                    event.getId(), expectedLeaseVersion, claimToken,
                    WebhookEventStatus.IGNORED, nextAttemptCount, null,
                    "Ignored stale payment.failed event for payment already captured via verification: " + paymentId,
                    now, now
            );
            return;
        }

        if (attempt == null) {
            attempt = new PaymentAttempt();
            attempt.setRazorpayPaymentId(paymentId);
        }
        attempt.setPaymentTransaction(tx);
        attempt.setBorrowing(borrowing);
        attempt.setRazorpayOrderId(orderId != null ? orderId : attempt.getRazorpayOrderId());
        attempt.setAmountPaise(sanitizePositiveAmount(event.getPayloadAmountPaise()));
        attempt.setCurrency(normalizeUpper(event.getPayloadCurrency(), 10));
        attempt.setPaymentMethod(normalizePaymentMethod(event.getPayloadMethod()));
        attempt.setAttemptStatus(PaymentAttemptStatus.FAILED);
        attempt.setFailureCode(truncate(trimToNull(event.getPayloadErrorCode()), 100));
        attempt.setFailureReason(truncate(trimToNull(event.getSanitizedErrorReason()), MAX_REASON_LENGTH));
        attempt.setLastWebhookEventId(event.getEventId());
        attempt.setOccurredAt(event.getEventOccurredAt() != null ? event.getEventOccurredAt() : now);
        paymentAttemptRepository.save(attempt);

        // Intentionally keep PaymentTransaction in CREATED (if still CREATED) so subsequent retry attempts can succeed.
        finalizeFencedOrThrow(
                event.getId(), expectedLeaseVersion, claimToken,
                WebhookEventStatus.PROCESSED, nextAttemptCount, null, null, now, now
        );
    }

    @Transactional
    public void handlePaymentCaptured(
            PaymentWebhookEvent event,
            RazorpayGatewayClient.RazorpayGatewayPayment gatewayPayment,
            long expectedLeaseVersion,
            String claimToken,
            int nextAttemptCount
    ) {
        Instant now = Instant.now();
        String eventPaymentId = trimToNull(event.getRazorpayPaymentId());
        String eventOrderId = trimToNull(event.getRazorpayOrderId());
        String gatewayOrderId = gatewayPayment != null ? trimToNull(gatewayPayment.orderId()) : null;
        String lookupOrderId = eventOrderId != null ? eventOrderId : gatewayOrderId;

        Borrowing borrowing = lockBorrowingByOrderId(lookupOrderId);
        PaymentTransaction tx = lookupOrderId != null
                ? paymentTransactionRepository.findByRazorpayOrderIdForUpdate(lookupOrderId).orElse(null)
                : null;
        PaymentAttempt attempt = eventPaymentId != null
                ? paymentAttemptRepository.findByRazorpayPaymentIdForUpdate(eventPaymentId).orElse(null)
                : null;

        if (gatewayPayment == null
                || eventPaymentId == null
                || !eventPaymentId.equals(trimToNull(gatewayPayment.id()))
                || gatewayOrderId == null
                || (eventOrderId != null && !eventOrderId.equals(gatewayOrderId))
                || !"captured".equalsIgnoreCase(trimToNull(gatewayPayment.status()))) {
            String statusNote = gatewayPayment != null ? trimToNull(gatewayPayment.status()) : "missing";
            escalateConflict(
                    event, expectedLeaseVersion, claimToken, nextAttemptCount,
                    borrowing, tx, attempt, lookupOrderId, eventPaymentId,
                    gatewayPayment != null ? sanitizePositiveAmount(gatewayPayment.amountPaise()) : sanitizePositiveAmount(event.getPayloadAmountPaise()),
                    gatewayPayment != null ? normalizeUpper(gatewayPayment.currency(), 10) : normalizeUpper(event.getPayloadCurrency(), 10),
                    gatewayPayment != null ? normalizePaymentMethod(gatewayPayment.method()) : normalizePaymentMethod(event.getPayloadMethod()),
                    ReconciliationReasonCode.GATEWAY_STATE_CONFLICT,
                    "Gateway payment did not verify as captured for matching order/payment (status: " + statusNote + ")",
                    now
            );
            return;
        }

        Long gwAmount = sanitizePositiveAmount(gatewayPayment.amountPaise());
        String gwCurrency = normalizeUpper(gatewayPayment.currency(), 10);
        String gwMethod = normalizePaymentMethod(gatewayPayment.method());

        if (tx == null || borrowing == null) {
            escalateConflict(
                    event, expectedLeaseVersion, claimToken, nextAttemptCount,
                    borrowing, tx, attempt, gatewayOrderId, eventPaymentId,
                    gwAmount, gwCurrency, gwMethod,
                    ReconciliationReasonCode.UNKNOWN_ORDER,
                    "No local payment transaction exists for Razorpay order " + gatewayOrderId,
                    now
            );
            return;
        }

        // Idempotent replay when exact same order + payment already settled this borrowing.
        if (tx.getStatus() == PaymentTransactionStatus.CAPTURED) {
            if (eventPaymentId.equals(tx.getRazorpayPaymentId())
                    && borrowing.getFinePaymentStatus() == FinePaymentStatus.PAID) {
                upsertCapturedAttempt(attempt, tx, borrowing, gatewayOrderId, eventPaymentId, gwAmount, gwCurrency, gwMethod, event, now);
                finalizeFencedOrThrow(
                        event.getId(), expectedLeaseVersion, claimToken,
                        WebhookEventStatus.PROCESSED, nextAttemptCount, null, null, now, now
                );
                return;
            }
            escalateConflict(
                    event, expectedLeaseVersion, claimToken, nextAttemptCount,
                    borrowing, tx, attempt, gatewayOrderId, eventPaymentId,
                    gwAmount, gwCurrency, gwMethod,
                    ReconciliationReasonCode.DUPLICATE_PAYMENT_ON_ORDER,
                    "Order " + gatewayOrderId + " already captured with payment " + tx.getRazorpayPaymentId(),
                    now
            );
            return;
        }

        if (tx.getStatus() != PaymentTransactionStatus.CREATED) {
            escalateConflict(
                    event, expectedLeaseVersion, claimToken, nextAttemptCount,
                    borrowing, tx, attempt, gatewayOrderId, eventPaymentId,
                    gwAmount, gwCurrency, gwMethod,
                    ReconciliationReasonCode.CANCELLED_ORDER_CAPTURED,
                    "Captured payment arrived for non-CREATED order in status " + tx.getStatus(),
                    now
            );
            return;
        }

        if (tx.getProvider() != PaymentProvider.RAZORPAY
                || !tx.getStudent().getId().equals(borrowing.getStudent().getId())) {
            escalateConflict(
                    event, expectedLeaseVersion, claimToken, nextAttemptCount,
                    borrowing, tx, attempt, gatewayOrderId, eventPaymentId,
                    gwAmount, gwCurrency, gwMethod,
                    ReconciliationReasonCode.GATEWAY_STATE_CONFLICT,
                    "Local payment transaction provider or ownership mismatch for order " + gatewayOrderId,
                    now
            );
            return;
        }

        Optional<PaymentTransaction> otherTxWithPayment = paymentTransactionRepository.findByRazorpayPaymentId(eventPaymentId);
        if (otherTxWithPayment.isPresent() && !otherTxWithPayment.get().getId().equals(tx.getId())) {
            escalateConflict(
                    event, expectedLeaseVersion, claimToken, nextAttemptCount,
                    borrowing, tx, attempt, gatewayOrderId, eventPaymentId,
                    gwAmount, gwCurrency, gwMethod,
                    ReconciliationReasonCode.GATEWAY_STATE_CONFLICT,
                    "Razorpay payment ID " + eventPaymentId + " is already bound to another transaction",
                    now
            );
            return;
        }

        if (borrowing.getFinePaymentStatus() == FinePaymentStatus.PAID
                || paymentTransactionRepository.existsByBorrowingIdAndStatus(borrowing.getId(), PaymentTransactionStatus.CAPTURED)) {
            ReconciliationReasonCode reasonCode = resolveAlreadyPaidReasonCode(borrowing);
            escalateConflict(
                    event, expectedLeaseVersion, claimToken, nextAttemptCount,
                    borrowing, tx, attempt, gatewayOrderId, eventPaymentId,
                    gwAmount, gwCurrency, gwMethod,
                    reasonCode,
                    reasonCode == ReconciliationReasonCode.OFFLINE_CASH_CONFLICT
                            ? "Borrowing " + borrowing.getId() + " fine was already settled offline before online webhook capture"
                            : "Borrowing " + borrowing.getId() + " fine was already paid by another online order",
                    now
            );
            return;
        }

        BorrowingStatus borrowingStatus = borrowing.getStatus();
        if (borrowingStatus != BorrowingStatus.RETURN_REQUESTED && borrowingStatus != BorrowingStatus.RETURNED) {
            escalateConflict(
                    event, expectedLeaseVersion, claimToken, nextAttemptCount,
                    borrowing, tx, attempt, gatewayOrderId, eventPaymentId,
                    gwAmount, gwCurrency, gwMethod,
                    ReconciliationReasonCode.INELIGIBLE_BORROWING_STATUS,
                    "Borrowing " + borrowing.getId() + " is in status " + borrowingStatus + " and cannot be settled online",
                    now
            );
            return;
        }

        if (!CURRENCY_INR.equalsIgnoreCase(gwCurrency) || !CURRENCY_INR.equalsIgnoreCase(tx.getCurrency())) {
            escalateConflict(
                    event, expectedLeaseVersion, claimToken, nextAttemptCount,
                    borrowing, tx, attempt, gatewayOrderId, eventPaymentId,
                    gwAmount, gwCurrency, gwMethod,
                    ReconciliationReasonCode.CURRENCY_MISMATCH,
                    "Currency mismatch: expected INR but gateway reported " + gwCurrency,
                    now
            );
            return;
        }

        Long currentFinePaise = toPaiseExactOrNull(borrowing.getFineAmount());
        if (borrowing.getFinePaymentStatus() != FinePaymentStatus.UNPAID
                || currentFinePaise == null
                || currentFinePaise <= 0
                || gwAmount == null
                || !gwAmount.equals(tx.getAmountPaise())
                || !gwAmount.equals(currentFinePaise)) {
            escalateConflict(
                    event, expectedLeaseVersion, claimToken, nextAttemptCount,
                    borrowing, tx, attempt, gatewayOrderId, eventPaymentId,
                    gwAmount, gwCurrency, gwMethod,
                    ReconciliationReasonCode.AMOUNT_MISMATCH,
                    "Amount mismatch: gatewayPaise=" + gwAmount + ", orderPaise=" + tx.getAmountPaise() + ", borrowingFinePaise=" + currentFinePaise,
                    now
            );
            return;
        }

        // First valid capture wins: settle PaymentTransaction, Borrowing, and PaymentAttempt atomically.
        tx.setRazorpayPaymentId(eventPaymentId);
        tx.setPaymentMethod(gwMethod);
        tx.setStatus(PaymentTransactionStatus.CAPTURED);
        tx.setFailureReason(null);
        tx.setVerifiedAt(now);
        paymentTransactionRepository.save(tx);

        borrowing.setFinePaymentStatus(FinePaymentStatus.PAID);
        if (borrowing.getFineCalculatedAt() == null) {
            borrowing.setFineCalculatedAt(now);
        }
        borrowingRepository.save(borrowing);

        upsertCapturedAttempt(attempt, tx, borrowing, gatewayOrderId, eventPaymentId, gwAmount, CURRENCY_INR, gwMethod, event, now);

        finalizeFencedOrThrow(
                event.getId(), expectedLeaseVersion, claimToken,
                WebhookEventStatus.PROCESSED, nextAttemptCount, null, null, now, now
        );
    }

    @Transactional
    public void handleRetryableOrExhaustedFailure(
            PaymentWebhookEvent event,
            long expectedLeaseVersion,
            String claimToken,
            int attemptCount,
            String sanitizedFailure
    ) {
        Instant now = Instant.now();
        int maxAttempts = razorpayProperties.getWebhookWorkerMaxAttempts();
        String safeError = truncate(trimToNull(sanitizedFailure), MAX_REASON_LENGTH);
        if (safeError == null) {
            safeError = "Gateway verification failed temporarily";
        }

        if (attemptCount >= maxAttempts) {
            String orderId = trimToNull(event.getRazorpayOrderId());
            String paymentId = trimToNull(event.getRazorpayPaymentId());
            Borrowing borrowing = lockBorrowingByOrderId(orderId);
            PaymentTransaction tx = orderId != null
                    ? paymentTransactionRepository.findByRazorpayOrderIdForUpdate(orderId).orElse(null)
                    : null;
            PaymentAttempt attempt = paymentId != null
                    ? paymentAttemptRepository.findByRazorpayPaymentIdForUpdate(paymentId).orElse(null)
                    : null;

            escalateConflict(
                    event, expectedLeaseVersion, claimToken, attemptCount,
                    borrowing, tx, attempt, orderId, paymentId,
                    sanitizePositiveAmount(event.getPayloadAmountPaise()),
                    normalizeUpper(event.getPayloadCurrency(), 10),
                    normalizePaymentMethod(event.getPayloadMethod()),
                    ReconciliationReasonCode.GATEWAY_STATE_CONFLICT,
                    "Webhook processing exhausted after " + attemptCount + " attempts: " + safeError,
                    now
            );
            return;
        }

        long backoffSeconds = Math.min(3600L, 15L * (1L << Math.min(Math.max(attemptCount - 1, 0), 8)));
        finalizeFencedOrThrow(
                event.getId(), expectedLeaseVersion, claimToken,
                WebhookEventStatus.RETRYABLE_FAILURE, attemptCount, now.plusSeconds(backoffSeconds),
                safeError, null, now
        );
    }

    @Transactional
    public void finalizeIgnoredEvent(
            PaymentWebhookEvent event,
            long expectedLeaseVersion,
            String claimToken,
            int nextAttemptCount,
            String reason
    ) {
        Instant now = Instant.now();
        finalizeFencedOrThrow(
                event.getId(), expectedLeaseVersion, claimToken,
                WebhookEventStatus.IGNORED, nextAttemptCount, null, reason, now, now
        );
    }

    private Borrowing lockBorrowingByOrderId(String orderId) {
        if (orderId == null) {
            return null;
        }
        Optional<Long> borrowingId = paymentTransactionRepository.findBorrowingIdByRazorpayOrderId(orderId);
        return borrowingId.flatMap(borrowingRepository::findByIdForUpdate).orElse(null);
    }

    private ReconciliationReasonCode resolveAlreadyPaidReasonCode(Borrowing borrowing) {
        boolean hasOfflineCash = paymentTransactionRepository.existsByBorrowingIdAndStatus(
                borrowing.getId(), PaymentTransactionStatus.CAPTURED)
                && paymentTransactionRepository.findAllByBorrowingIdAndStatus(
                        borrowing.getId(), PaymentTransactionStatus.CAPTURED)
                .stream()
                .anyMatch(t -> t.getProvider() == PaymentProvider.OFFLINE_CASH);

        boolean hasAnyCapturedRazorpay = paymentTransactionRepository.findAllByBorrowingIdAndStatus(
                        borrowing.getId(), PaymentTransactionStatus.CAPTURED)
                .stream()
                .anyMatch(t -> t.getProvider() == PaymentProvider.RAZORPAY);

        if (hasOfflineCash || !hasAnyCapturedRazorpay) {
            return ReconciliationReasonCode.OFFLINE_CASH_CONFLICT;
        }
        return ReconciliationReasonCode.ALREADY_PAID_BORROWING;
    }

    private void upsertCapturedAttempt(
            PaymentAttempt existingAttempt,
            PaymentTransaction tx,
            Borrowing borrowing,
            String orderId,
            String paymentId,
            Long amountPaise,
            String currency,
            String method,
            PaymentWebhookEvent event,
            Instant now
    ) {
        PaymentAttempt attempt = existingAttempt != null ? existingAttempt : new PaymentAttempt();
        attempt.setPaymentTransaction(tx);
        attempt.setBorrowing(borrowing);
        attempt.setRazorpayOrderId(orderId);
        attempt.setRazorpayPaymentId(paymentId);
        attempt.setAmountPaise(sanitizePositiveAmount(amountPaise));
        attempt.setCurrency(currency);
        attempt.setPaymentMethod(method);
        attempt.setAttemptStatus(PaymentAttemptStatus.CAPTURED);
        attempt.setFailureCode(null);
        attempt.setFailureReason(null);
        attempt.setLastWebhookEventId(event.getEventId());
        attempt.setOccurredAt(event.getEventOccurredAt() != null ? event.getEventOccurredAt() : now);
        paymentAttemptRepository.save(attempt);
    }

    private void escalateConflict(
            PaymentWebhookEvent event,
            long expectedLeaseVersion,
            String claimToken,
            int nextAttemptCount,
            Borrowing borrowing,
            PaymentTransaction tx,
            PaymentAttempt existingAttempt,
            String orderId,
            String paymentId,
            Long amountPaise,
            String currency,
            String method,
            ReconciliationReasonCode reasonCode,
            String description,
            Instant now
    ) {
        String safeDescription = truncate(description, MAX_REASON_LENGTH);
        if (safeDescription == null) {
            safeDescription = reasonCode.name();
        }

        PaymentAttempt savedAttempt = existingAttempt;
        if (paymentId != null) {
            PaymentAttempt attempt = existingAttempt != null ? existingAttempt : new PaymentAttempt();
            if (attempt.getAttemptStatus() != PaymentAttemptStatus.CAPTURED) {
                attempt.setPaymentTransaction(tx);
                attempt.setBorrowing(borrowing);
                attempt.setRazorpayOrderId(orderId != null ? orderId : attempt.getRazorpayOrderId());
                attempt.setRazorpayPaymentId(paymentId);
                attempt.setAmountPaise(sanitizePositiveAmount(amountPaise));
                attempt.setCurrency(currency);
                attempt.setPaymentMethod(method);
                attempt.setAttemptStatus(PaymentAttemptStatus.RECONCILIATION_REQUIRED);
                attempt.setFailureCode(reasonCode.name());
                attempt.setFailureReason(safeDescription);
                attempt.setLastWebhookEventId(event.getEventId());
                attempt.setOccurredAt(event.getEventOccurredAt() != null ? event.getEventOccurredAt() : now);
                savedAttempt = paymentAttemptRepository.save(attempt);
            }
        }

        if (paymentId != null && !paymentReconciliationRepository.existsByRazorpayPaymentId(paymentId)) {
            PaymentReconciliation reconciliation = new PaymentReconciliation();
            reconciliation.setWebhookEvent(event);
            reconciliation.setPaymentAttempt(savedAttempt);
            reconciliation.setBorrowing(borrowing);
            reconciliation.setPaymentTransaction(tx);
            reconciliation.setRazorpayOrderId(orderId);
            reconciliation.setRazorpayPaymentId(paymentId);
            reconciliation.setAmountPaise(sanitizePositiveAmount(amountPaise));
            reconciliation.setCurrency(currency);
            reconciliation.setReasonCode(reasonCode);
            reconciliation.setDescription(safeDescription);
            reconciliation.setStatus(ReconciliationStatus.OPEN);
            paymentReconciliationRepository.save(reconciliation);
        }

        finalizeFencedOrThrow(
                event.getId(), expectedLeaseVersion, claimToken,
                WebhookEventStatus.RECONCILIATION_REQUIRED, nextAttemptCount,
                null, safeDescription, now, now
        );
    }

    private void finalizeFencedOrThrow(
            Long eventDbId,
            long expectedLeaseVersion,
            String claimToken,
            WebhookEventStatus targetStatus,
            int attemptCount,
            Instant nextRetryAt,
            String lastError,
            Instant processedAt,
            Instant now
    ) {
        int updated = paymentWebhookEventRepository.finalizeWithLeaseCheck(
                eventDbId,
                expectedLeaseVersion,
                claimToken,
                targetStatus,
                attemptCount,
                nextRetryAt,
                truncate(lastError, MAX_REASON_LENGTH),
                processedAt,
                now
        );
        if (updated == 0) {
            throw new StaleWorkerLeaseException(
                    "Lost webhook lease before finalizing event id=" + eventDbId
                            + " (expected leaseVersion=" + expectedLeaseVersion + ")");
        }
    }

    private static Long toPaiseExactOrNull(BigDecimal amountInr) {
        if (amountInr == null) {
            return null;
        }
        return amountInr.setScale(2, RoundingMode.HALF_UP)
                .movePointRight(2)
                .longValueExact();
    }

    private static Long sanitizePositiveAmount(Long amountPaise) {
        return (amountPaise != null && amountPaise > 0) ? amountPaise : null;
    }

    private static String normalizePaymentMethod(String method) {
        String trimmed = trimToNull(method);
        if (trimmed == null) {
            return null;
        }
        return truncate(trimmed.toLowerCase(Locale.ROOT), MAX_PAYMENT_METHOD_LENGTH);
    }

    private static String normalizeUpper(String value, int maxLen) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            return null;
        }
        return truncate(trimmed.toUpperCase(Locale.ROOT), maxLen);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() > maxLen ? value.substring(0, maxLen) : value;
    }
}
