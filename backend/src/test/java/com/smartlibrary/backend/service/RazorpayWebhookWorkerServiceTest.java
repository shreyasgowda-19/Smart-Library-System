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
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.entity.WebhookEventStatus;
import com.smartlibrary.backend.exception.PaymentGatewayException;
import com.smartlibrary.backend.exception.StaleWorkerLeaseException;
import com.smartlibrary.backend.repository.BorrowingRepository;
import com.smartlibrary.backend.repository.PaymentAttemptRepository;
import com.smartlibrary.backend.repository.PaymentReconciliationRepository;
import com.smartlibrary.backend.repository.PaymentTransactionRepository;
import com.smartlibrary.backend.repository.PaymentWebhookEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RazorpayWebhookWorkerServiceTest {

    @Mock
    private PaymentWebhookEventRepository paymentWebhookEventRepository;

    @Mock
    private PaymentAttemptRepository paymentAttemptRepository;

    @Mock
    private PaymentReconciliationRepository paymentReconciliationRepository;

    @Mock
    private PaymentTransactionRepository paymentTransactionRepository;

    @Mock
    private BorrowingRepository borrowingRepository;

    @Mock
    private RazorpayGatewayClient razorpayGatewayClient;

    private RazorpayProperties razorpayProperties;
    private WebhookWorkerTxCoordinator txCoordinator;
    private RazorpayWebhookWorkerService workerService;

    private User student;
    private Borrowing borrowing;
    private PaymentTransaction createdTx;

    @BeforeEach
    void setUp() {
        razorpayProperties = new RazorpayProperties();
        razorpayProperties.setWebhookWorkerBatchSize(5);
        razorpayProperties.setWebhookWorkerMaxAttempts(3);
        razorpayProperties.setWebhookLeaseTimeoutSeconds(300);
        razorpayProperties.setWebhookRetentionDays(30);
        razorpayProperties.setWebhookWorkerId("worker-node-1");

        txCoordinator = new WebhookWorkerTxCoordinator(
                paymentWebhookEventRepository,
                paymentAttemptRepository,
                paymentReconciliationRepository,
                paymentTransactionRepository,
                borrowingRepository,
                razorpayProperties
        );
        workerService = new RazorpayWebhookWorkerService(txCoordinator, razorpayGatewayClient, razorpayProperties);

        student = new User();
        student.setId(10L);
        student.setFullName("Rahul Sharma");
        student.setEmail("student@library.org");
        student.setRole(UserRole.STUDENT);

        borrowing = new Borrowing();
        borrowing.setId(100L);
        borrowing.setStudent(student);
        borrowing.setStatus(BorrowingStatus.RETURN_REQUESTED);
        borrowing.setFineAmount(new BigDecimal("15.00"));
        borrowing.setFinePaymentStatus(FinePaymentStatus.UNPAID);

        createdTx = new PaymentTransaction();
        createdTx.setId(500L);
        createdTx.setBorrowing(borrowing);
        createdTx.setStudent(student);
        createdTx.setProvider(PaymentProvider.RAZORPAY);
        createdTx.setRazorpayOrderId("order_100");
        createdTx.setAmountPaise(1500L);
        createdTx.setAmountInr(new BigDecimal("15.00"));
        createdTx.setCurrency("INR");
        createdTx.setStatus(PaymentTransactionStatus.CREATED);

        lenient().when(paymentWebhookEventRepository.finalizeWithLeaseCheck(
                anyLong(), anyLong(), anyString(), any(), anyInt(), any(), any(), any(), any()))
                .thenReturn(1);
    }

    @Test
    void emptyClaimBatchNeverCallsClaimEventsByIdsAndEnforcesSafeLeaseMargin() {
        razorpayProperties.setWebhookWorkerBatchSize(20);
        when(paymentWebhookEventRepository.lockNextEligibleEventIdsForClaim(6)).thenReturn(List.of());

        int count = workerService.pollAndProcess();

        assertThat(count).isZero();
        assertThat(razorpayProperties.resolveEffectiveWorkerBatchSize()).isEqualTo(6);
        assertThat(razorpayProperties.isWorkerLeaseMarginAdequate()).isTrue();
        assertThat(new RazorpayProperties().isWorkerLeaseMarginAdequate()).isTrue();
        assertThat(new RazorpayProperties().getWebhookWorkerBatchSize()).isEqualTo(5);
        verify(paymentWebhookEventRepository, never()).claimEventsByIds(any(), any(), any());
        verify(paymentWebhookEventRepository).recoverStaleProcessingLeases(eq(300L), anyString());
        verify(paymentWebhookEventRepository).deleteRetentionExpiredEvents(any());
    }

    @Test
    void paymentFailedRecordsAttemptAndKeepsOrderCreatedForSubsequentRetryCapture() {
        PaymentWebhookEvent failedEvent = buildClaimedEvent(1L, "evt_fail_1", "payment.failed", "order_100", "pay_fail_1", 1500L);
        failedEvent.setPayloadMethod("upi");
        failedEvent.setPayloadErrorCode("BAD_REQUEST_ERROR");
        failedEvent.setSanitizedErrorReason("UPI collect expired");

        when(paymentTransactionRepository.findBorrowingIdByRazorpayOrderId("order_100")).thenReturn(Optional.of(100L));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_100")).thenReturn(Optional.of(createdTx));
        when(paymentAttemptRepository.findByRazorpayPaymentIdForUpdate("pay_fail_1")).thenReturn(Optional.empty());
        when(paymentAttemptRepository.save(any(PaymentAttempt.class))).thenAnswer(inv -> inv.getArgument(0));

        workerService.processClaimedEvent(failedEvent);

        ArgumentCaptor<PaymentAttempt> attemptCaptor = ArgumentCaptor.forClass(PaymentAttempt.class);
        verify(paymentAttemptRepository).save(attemptCaptor.capture());
        assertThat(attemptCaptor.getValue().getAttemptStatus()).isEqualTo(PaymentAttemptStatus.FAILED);
        assertThat(attemptCaptor.getValue().getRazorpayPaymentId()).isEqualTo("pay_fail_1");
        assertThat(createdTx.getStatus()).isEqualTo(PaymentTransactionStatus.CREATED);
        assertThat(borrowing.getFinePaymentStatus()).isEqualTo(FinePaymentStatus.UNPAID);

        // Now a subsequent UPI retry succeeds on the same order with pay_ok_2.
        PaymentWebhookEvent capturedEvent = buildClaimedEvent(2L, "evt_cap_2", "payment.captured", "order_100", "pay_ok_2", 1500L);
        when(razorpayGatewayClient.fetchPayment("pay_ok_2"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment("pay_ok_2", "order_100", 1500L, "INR", "captured", "upi"));
        when(paymentAttemptRepository.findByRazorpayPaymentIdForUpdate("pay_ok_2")).thenReturn(Optional.empty());

        workerService.processClaimedEvent(capturedEvent);

        assertThat(createdTx.getStatus()).isEqualTo(PaymentTransactionStatus.CAPTURED);
        assertThat(createdTx.getRazorpayPaymentId()).isEqualTo("pay_ok_2");
        assertThat(borrowing.getFinePaymentStatus()).isEqualTo(FinePaymentStatus.PAID);
        verify(paymentWebhookEventRepository).finalizeWithLeaseCheck(
                eq(2L), eq(1L), eq("claim-token-2"), eq(WebhookEventStatus.PROCESSED), eq(1), isNull(), isNull(), any(), any());
    }

    @Test
    void latePaymentFailedDoesNotDowngradeCapturedAttempt() {
        PaymentWebhookEvent failedEvent = buildClaimedEvent(3L, "evt_late_fail", "payment.failed", "order_100", "pay_ok_1", 1500L);
        PaymentAttempt capturedAttempt = new PaymentAttempt();
        capturedAttempt.setRazorpayPaymentId("pay_ok_1");
        capturedAttempt.setAttemptStatus(PaymentAttemptStatus.CAPTURED);

        when(paymentTransactionRepository.findBorrowingIdByRazorpayOrderId("order_100")).thenReturn(Optional.of(100L));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_100")).thenReturn(Optional.of(createdTx));
        when(paymentAttemptRepository.findByRazorpayPaymentIdForUpdate("pay_ok_1")).thenReturn(Optional.of(capturedAttempt));

        workerService.processClaimedEvent(failedEvent);

        assertThat(capturedAttempt.getAttemptStatus()).isEqualTo(PaymentAttemptStatus.CAPTURED);
        verify(paymentAttemptRepository, never()).save(any());
        verify(paymentWebhookEventRepository).finalizeWithLeaseCheck(
                eq(3L), eq(1L), eq("claim-token-3"), eq(WebhookEventStatus.IGNORED), eq(1), isNull(), anyString(), any(), any());
    }

    @Test
    void acquiresLocksInDeterministicBorrowingThenTransactionThenAttemptOrder() {
        PaymentWebhookEvent event = buildClaimedEvent(4L, "evt_cap_order", "payment.captured", "order_100", "pay_ok_4", 1500L);
        when(razorpayGatewayClient.fetchPayment("pay_ok_4"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment("pay_ok_4", "order_100", 1500L, "INR", "captured", "card"));
        when(paymentTransactionRepository.findBorrowingIdByRazorpayOrderId("order_100")).thenReturn(Optional.of(100L));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_100")).thenReturn(Optional.of(createdTx));
        when(paymentAttemptRepository.findByRazorpayPaymentIdForUpdate("pay_ok_4")).thenReturn(Optional.empty());

        workerService.processClaimedEvent(event);

        InOrder lockOrder = inOrder(borrowingRepository, paymentTransactionRepository, paymentAttemptRepository);
        lockOrder.verify(borrowingRepository).findByIdForUpdate(100L);
        lockOrder.verify(paymentTransactionRepository).findByRazorpayOrderIdForUpdate("order_100");
        lockOrder.verify(paymentAttemptRepository).findByRazorpayPaymentIdForUpdate("pay_ok_4");
    }

    @Test
    void duplicateCaptureOnSameOrderCreatesReconciliationWithoutOverwritingWinner() {
        createdTx.setStatus(PaymentTransactionStatus.CAPTURED);
        createdTx.setRazorpayPaymentId("pay_winner");
        borrowing.setFinePaymentStatus(FinePaymentStatus.PAID);

        PaymentWebhookEvent dupEvent = buildClaimedEvent(5L, "evt_dup_pay", "payment.captured", "order_100", "pay_second", 1500L);
        when(razorpayGatewayClient.fetchPayment("pay_second"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment("pay_second", "order_100", 1500L, "INR", "captured", "upi"));
        when(paymentTransactionRepository.findBorrowingIdByRazorpayOrderId("order_100")).thenReturn(Optional.of(100L));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_100")).thenReturn(Optional.of(createdTx));
        when(paymentAttemptRepository.findByRazorpayPaymentIdForUpdate("pay_second")).thenReturn(Optional.empty());
        when(paymentAttemptRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        workerService.processClaimedEvent(dupEvent);

        ArgumentCaptor<PaymentReconciliation> reconCaptor = ArgumentCaptor.forClass(PaymentReconciliation.class);
        verify(paymentReconciliationRepository).save(reconCaptor.capture());
        assertThat(reconCaptor.getValue().getReasonCode()).isEqualTo(ReconciliationReasonCode.DUPLICATE_PAYMENT_ON_ORDER);
        assertThat(reconCaptor.getValue().getStatus()).isEqualTo(ReconciliationStatus.OPEN);
        assertThat(createdTx.getRazorpayPaymentId()).isEqualTo("pay_winner");
    }

    @Test
    void cancelledOrderCaptureAndOfflineCashConflictAndUnknownOrderCreateReconciliations() {
        // 1. Cancelled order captured
        createdTx.setStatus(PaymentTransactionStatus.CANCELLED);
        PaymentWebhookEvent cancelledEvt = buildClaimedEvent(6L, "evt_cancelled", "payment.captured", "order_100", "pay_cancel_6", 1500L);
        when(razorpayGatewayClient.fetchPayment("pay_cancel_6"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment("pay_cancel_6", "order_100", 1500L, "INR", "captured", "upi"));
        when(paymentTransactionRepository.findBorrowingIdByRazorpayOrderId("order_100")).thenReturn(Optional.of(100L));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_100")).thenReturn(Optional.of(createdTx));
        when(paymentAttemptRepository.findByRazorpayPaymentIdForUpdate("pay_cancel_6")).thenReturn(Optional.empty());
        when(paymentAttemptRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        workerService.processClaimedEvent(cancelledEvt);
        assertThat(borrowing.getFinePaymentStatus()).isEqualTo(FinePaymentStatus.UNPAID);

        ArgumentCaptor<PaymentReconciliation> reconCaptor = ArgumentCaptor.forClass(PaymentReconciliation.class);
        verify(paymentReconciliationRepository).save(reconCaptor.capture());
        assertThat(reconCaptor.getValue().getReasonCode()).isEqualTo(ReconciliationReasonCode.CANCELLED_ORDER_CAPTURED);

        // 2. Offline cash conflict
        createdTx.setStatus(PaymentTransactionStatus.CREATED);
        borrowing.setFinePaymentStatus(FinePaymentStatus.PAID);
        PaymentWebhookEvent cashConflictEvt = buildClaimedEvent(7L, "evt_cash", "payment.captured", "order_100", "pay_cash_7", 1500L);
        when(razorpayGatewayClient.fetchPayment("pay_cash_7"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment("pay_cash_7", "order_100", 1500L, "INR", "captured", "upi"));
        when(paymentAttemptRepository.findByRazorpayPaymentIdForUpdate("pay_cash_7")).thenReturn(Optional.empty());

        workerService.processClaimedEvent(cashConflictEvt);

        ArgumentCaptor<PaymentReconciliation> cashCaptor = ArgumentCaptor.forClass(PaymentReconciliation.class);
        verify(paymentReconciliationRepository, org.mockito.Mockito.times(2)).save(cashCaptor.capture());
        assertThat(cashCaptor.getValue().getReasonCode()).isEqualTo(ReconciliationReasonCode.OFFLINE_CASH_CONFLICT);

        // 3. Unknown order
        PaymentWebhookEvent unknownEvt = buildClaimedEvent(8L, "evt_unknown", "payment.captured", "order_missing", "pay_unk_8", 1500L);
        when(razorpayGatewayClient.fetchPayment("pay_unk_8"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment("pay_unk_8", "order_missing", 1500L, "INR", "captured", "upi"));
        when(paymentTransactionRepository.findBorrowingIdByRazorpayOrderId("order_missing")).thenReturn(Optional.empty());
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_missing")).thenReturn(Optional.empty());
        when(paymentAttemptRepository.findByRazorpayPaymentIdForUpdate("pay_unk_8")).thenReturn(Optional.empty());

        workerService.processClaimedEvent(unknownEvt);

        ArgumentCaptor<PaymentReconciliation> unknownCaptor = ArgumentCaptor.forClass(PaymentReconciliation.class);
        verify(paymentReconciliationRepository, org.mockito.Mockito.times(3)).save(unknownCaptor.capture());
        assertThat(unknownCaptor.getValue().getReasonCode()).isEqualTo(ReconciliationReasonCode.UNKNOWN_ORDER);
    }

    @Test
    void transientGatewayErrorRetriesThenEscalatesAfterMaxAttempts() {
        PaymentWebhookEvent retryEvt = buildClaimedEvent(9L, "evt_retry_1", "payment.captured", "order_100", "pay_retry_9", 1500L);
        retryEvt.setAttemptCount(0);
        when(razorpayGatewayClient.fetchPayment("pay_retry_9")).thenThrow(new PaymentGatewayException("Razorpay 503"));

        workerService.processClaimedEvent(retryEvt);

        verify(paymentWebhookEventRepository).finalizeWithLeaseCheck(
                eq(9L), eq(1L), eq("claim-token-9"), eq(WebhookEventStatus.RETRYABLE_FAILURE),
                eq(1), any(Instant.class), anyString(), isNull(), any());

        // Exhausted on attempt #3 -> escalates to RECONCILIATION_REQUIRED
        PaymentWebhookEvent exhaustedEvt = buildClaimedEvent(10L, "evt_exhaust_1", "payment.captured", "order_100", "pay_ex_10", 1500L);
        exhaustedEvt.setAttemptCount(2);
        when(razorpayGatewayClient.fetchPayment("pay_ex_10")).thenThrow(new PaymentGatewayException("Razorpay 503"));
        when(paymentTransactionRepository.findBorrowingIdByRazorpayOrderId("order_100")).thenReturn(Optional.of(100L));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_100")).thenReturn(Optional.of(createdTx));
        when(paymentAttemptRepository.findByRazorpayPaymentIdForUpdate("pay_ex_10")).thenReturn(Optional.empty());
        when(paymentAttemptRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        workerService.processClaimedEvent(exhaustedEvt);

        ArgumentCaptor<PaymentReconciliation> reconCaptor = ArgumentCaptor.forClass(PaymentReconciliation.class);
        verify(paymentReconciliationRepository).save(reconCaptor.capture());
        assertThat(reconCaptor.getValue().getReasonCode()).isEqualTo(ReconciliationReasonCode.GATEWAY_STATE_CONFLICT);
        verify(paymentWebhookEventRepository).finalizeWithLeaseCheck(
                eq(10L), eq(1L), eq("claim-token-10"), eq(WebhookEventStatus.RECONCILIATION_REQUIRED),
                eq(3), isNull(), anyString(), any(), any());
    }

    @Test
    void lostLeaseThrowsStaleWorkerLeaseExceptionInsideCoordinatorToTriggerRollback() {
        PaymentWebhookEvent event = buildClaimedEvent(11L, "evt_stale_fence", "payment.captured", "order_100", "pay_stale_11", 1500L);
        RazorpayGatewayClient.RazorpayGatewayPayment gw =
                new RazorpayGatewayClient.RazorpayGatewayPayment("pay_stale_11", "order_100", 1500L, "INR", "captured", "upi");

        when(paymentTransactionRepository.findBorrowingIdByRazorpayOrderId("order_100")).thenReturn(Optional.of(100L));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_100")).thenReturn(Optional.of(createdTx));
        when(paymentAttemptRepository.findByRazorpayPaymentIdForUpdate("pay_stale_11")).thenReturn(Optional.empty());
        when(paymentWebhookEventRepository.finalizeWithLeaseCheck(
                eq(11L), eq(1L), eq("claim-token-11"), any(), anyInt(), any(), any(), any(), any()))
                .thenReturn(0);

        assertThatThrownBy(() -> txCoordinator.handlePaymentCaptured(event, gw, 1L, "claim-token-11", 1))
                .isInstanceOf(StaleWorkerLeaseException.class);
    }

    @Test
    void missingPaymentIdFinalizesTerminalReconciliationRequiredWithoutInsertingInvalidReconciliation() {
        PaymentWebhookEvent missingPaymentIdEvent =
                buildClaimedEvent(12L, "sha256:abc", "payment.captured", "order_100", null, 1500L);

        when(paymentTransactionRepository.findBorrowingIdByRazorpayOrderId("order_100")).thenReturn(Optional.of(100L));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_100")).thenReturn(Optional.of(createdTx));

        workerService.processClaimedEvent(missingPaymentIdEvent);

        verify(paymentReconciliationRepository, never()).save(any());
        verify(paymentAttemptRepository, never()).save(any());
        verify(razorpayGatewayClient, never()).fetchPayment(any());
        verify(paymentWebhookEventRepository).finalizeWithLeaseCheck(
                eq(12L), eq(1L), eq("claim-token-12"), eq(WebhookEventStatus.RECONCILIATION_REQUIRED),
                eq(1), isNull(), anyString(), any(Instant.class), any(Instant.class));
    }

    @Test
    void paymentFailedArrivingAfterSynchronousCaptureIsIgnoredWithoutCreatingFailedAttempt() {
        createdTx.setStatus(PaymentTransactionStatus.CAPTURED);
        createdTx.setRazorpayPaymentId("pay_sync_100");
        borrowing.setFinePaymentStatus(FinePaymentStatus.PAID);

        PaymentWebhookEvent staleFailEvent =
                buildClaimedEvent(13L, "sha256:def", "payment.failed", "order_100", "pay_sync_100", 1500L);

        when(paymentTransactionRepository.findBorrowingIdByRazorpayOrderId("order_100")).thenReturn(Optional.of(100L));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_100")).thenReturn(Optional.of(createdTx));
        when(paymentAttemptRepository.findByRazorpayPaymentIdForUpdate("pay_sync_100")).thenReturn(Optional.empty());

        workerService.processClaimedEvent(staleFailEvent);

        verify(paymentAttemptRepository, never()).save(any());
        assertThat(createdTx.getStatus()).isEqualTo(PaymentTransactionStatus.CAPTURED);
        assertThat(borrowing.getFinePaymentStatus()).isEqualTo(FinePaymentStatus.PAID);
        verify(paymentWebhookEventRepository).finalizeWithLeaseCheck(
                eq(13L), eq(1L), eq("claim-token-13"), eq(WebhookEventStatus.IGNORED),
                eq(1), isNull(), anyString(), any(Instant.class), any(Instant.class));
    }

    @Test
    void pollAndProcessDoesNotCallGatewayWhenDuplicateWebhookLeftZeroNewEvents() {
        when(paymentWebhookEventRepository.lockNextEligibleEventIdsForClaim(5)).thenReturn(List.of());

        workerService.pollAndProcess();

        verify(razorpayGatewayClient, never()).fetchPayment(any());
    }

    private PaymentWebhookEvent buildClaimedEvent(
            Long id,
            String eventId,
            String eventType,
            String orderId,
            String paymentId,
            Long amountPaise
    ) {
        PaymentWebhookEvent event = new PaymentWebhookEvent();
        event.setId(id);
        event.setEventId(eventId);
        event.setEventType(eventType);
        event.setRazorpayOrderId(orderId);
        event.setRazorpayPaymentId(paymentId);
        event.setPayloadAmountPaise(amountPaise);
        event.setPayloadCurrency("INR");
        event.setStatus(WebhookEventStatus.PROCESSING);
        event.setLeaseVersion(1L);
        event.setClaimToken("claim-token-" + id);
        event.setAttemptCount(0);
        return event;
    }
}
