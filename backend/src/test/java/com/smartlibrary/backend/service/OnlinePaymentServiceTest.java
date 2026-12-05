package com.smartlibrary.backend.service;

import com.smartlibrary.backend.config.RazorpayProperties;
import com.smartlibrary.backend.dto.PaymentTransactionResponse;
import com.smartlibrary.backend.dto.RazorpayOrderResponse;
import com.smartlibrary.backend.dto.VerifyRazorpayPaymentRequest;
import com.smartlibrary.backend.entity.Book;
import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.entity.FinePaymentStatus;
import com.smartlibrary.backend.entity.PaymentProvider;
import com.smartlibrary.backend.entity.PaymentTransaction;
import com.smartlibrary.backend.entity.PaymentTransactionStatus;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.exception.InvalidBorrowingOperationException;
import com.smartlibrary.backend.exception.InvalidPaymentVerificationException;
import com.smartlibrary.backend.exception.PaymentConfigurationException;
import com.smartlibrary.backend.repository.BorrowingRepository;
import com.smartlibrary.backend.repository.PaymentTransactionRepository;
import com.smartlibrary.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OnlinePaymentServiceTest {

    private static final String TEST_KEY_ID = "rzp_test_1234567890";
    private static final String TEST_KEY_SECRET = "test_secret_not_real_987654";

    @Mock
    private BorrowingRepository borrowingRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PaymentTransactionRepository paymentTransactionRepository;

    @Mock
    private RazorpayGatewayClient razorpayGatewayClient;

    private RazorpaySignatureVerifier signatureVerifier;
    private RazorpayProperties razorpayProperties;
    private OnlinePaymentService onlinePaymentService;

    @BeforeEach
    void setUp() {
        signatureVerifier = new RazorpaySignatureVerifier();
        razorpayProperties = new RazorpayProperties();
        razorpayProperties.setKeyId(TEST_KEY_ID);
        razorpayProperties.setKeySecret(TEST_KEY_SECRET);
        razorpayProperties.setTestModeOnly(true);

        onlinePaymentService = new OnlinePaymentService(
                borrowingRepository,
                userRepository,
                paymentTransactionRepository,
                razorpayGatewayClient,
                signatureVerifier,
                razorpayProperties,
                new BigDecimal("5.00"),
                "Asia/Kolkata"
        );
    }

    @Test
    void createOrderCreatesRazorpayOrderAndReusesMatchingPendingOrder() {
        User student = buildStudent(20L, "student@library.org");
        Borrowing borrowing = buildBorrowing(
                100L, student, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.UNPAID
        );

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.existsByBorrowingIdAndStatus(100L, PaymentTransactionStatus.CAPTURED))
                .thenReturn(false);
        when(paymentTransactionRepository.findAllByBorrowingIdAndStatus(100L, PaymentTransactionStatus.CREATED))
                .thenReturn(List.of());
        when(razorpayGatewayClient.createOrder(anyLong(), anyString(), anyString(), anyLong(), anyLong()))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayOrder(
                        "order_test_100", 1500L, "INR", "lib_br_100", "created"
                ));
        when(paymentTransactionRepository.save(any(PaymentTransaction.class))).thenAnswer(inv -> {
            PaymentTransaction tx = inv.getArgument(0);
            tx.setId(500L);
            return tx;
        });

        RazorpayOrderResponse response = onlinePaymentService.createRazorpayOrder(100L, "student@library.org");

        assertEquals(500L, response.transactionId());
        assertEquals("order_test_100", response.razorpayOrderId());
        assertEquals(TEST_KEY_ID, response.keyId());
        assertEquals(1500L, response.amountPaise());
        assertEquals(new BigDecimal("15.00"), response.amountInr());
        assertEquals("INR", response.currency());
        assertEquals(PaymentTransactionStatus.CREATED, response.status());

        // Second call reuses existing CREATED order of matching amount without hitting Razorpay again
        PaymentTransaction existingOrder = new PaymentTransaction(
                borrowing, student, PaymentProvider.RAZORPAY, "order_test_100",
                1500L, new BigDecimal("15.00"), "INR", PaymentTransactionStatus.CREATED
        );
        existingOrder.setId(500L);
        when(paymentTransactionRepository.findAllByBorrowingIdAndStatus(100L, PaymentTransactionStatus.CREATED))
                .thenReturn(List.of(existingOrder));

        RazorpayOrderResponse reused = onlinePaymentService.createRazorpayOrder(100L, "student@library.org");
        assertEquals("order_test_100", reused.razorpayOrderId());
        verify(razorpayGatewayClient).createOrder(anyLong(), anyString(), anyString(), anyLong(), anyLong());
    }

    @Test
    void createOrderSucceedsForLegacyReturnedUnpaidBorrowingAndCancelsStaleOrder() {
        User student = buildStudent(20L, "student@library.org");
        LocalDate istToday = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        Borrowing legacyReturned = buildBorrowing(
                101L, student, BorrowingStatus.RETURNED,
                new BigDecimal("25.00"), FinePaymentStatus.UNPAID
        );
        legacyReturned.setReturnDate(istToday.minusDays(1));
        legacyReturned.setReturnRequestDate(null);
        legacyReturned.setFineCalculatedAt(Instant.now().minusSeconds(3600));

        PaymentTransaction staleTx = new PaymentTransaction(
                legacyReturned, student, PaymentProvider.RAZORPAY, "order_stale_99",
                1000L, new BigDecimal("10.00"), "INR", PaymentTransactionStatus.CREATED
        );
        staleTx.setId(499L);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(101L)).thenReturn(Optional.of(legacyReturned));
        when(paymentTransactionRepository.existsByBorrowingIdAndStatus(101L, PaymentTransactionStatus.CAPTURED))
                .thenReturn(false);
        when(paymentTransactionRepository.findAllByBorrowingIdAndStatus(101L, PaymentTransactionStatus.CREATED))
                .thenReturn(List.of(staleTx));
        when(razorpayGatewayClient.createOrder(anyLong(), anyString(), anyString(), anyLong(), anyLong()))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayOrder(
                        "order_fresh_101", 2500L, "INR", "lib_br_101", "created"
                ));
        when(paymentTransactionRepository.save(any(PaymentTransaction.class))).thenAnswer(inv -> {
            PaymentTransaction tx = inv.getArgument(0);
            if (tx.getId() == null) {
                tx.setId(501L);
            }
            return tx;
        });

        RazorpayOrderResponse response = onlinePaymentService.createRazorpayOrder(101L, "student@library.org");

        assertEquals(PaymentTransactionStatus.CANCELLED, staleTx.getStatus());
        assertEquals("order_fresh_101", response.razorpayOrderId());
        assertEquals(2500L, response.amountPaise());
    }

    @Test
    void createOrderRejectsAnotherStudentsBorrowing() {
        User requester = buildStudent(20L, "one@library.org");
        User owner = buildStudent(21L, "two@library.org");
        Borrowing borrowing = buildBorrowing(
                100L, owner, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.UNPAID
        );

        when(userRepository.findByEmailIgnoreCase("one@library.org")).thenReturn(Optional.of(requester));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));

        assertThrows(AccessDeniedException.class,
                () -> onlinePaymentService.createRazorpayOrder(100L, "one@library.org"));
        verify(razorpayGatewayClient, never()).createOrder(anyLong(), anyString(), anyString(), anyLong(), anyLong());
    }

    @Test
    void createOrderRejectsNonStudentUser() {
        User librarian = new User("Lib", "lib@library.org", "$2a$10$hash", UserRole.LIBRARIAN);
        librarian.setId(10L);
        when(userRepository.findByEmailIgnoreCase("lib@library.org")).thenReturn(Optional.of(librarian));

        assertThrows(AccessDeniedException.class,
                () -> onlinePaymentService.createRazorpayOrder(100L, "lib@library.org"));
    }

    @Test
    void createOrderRejectsIssuedOverdueNoneAndPaidCases() {
        User student = buildStudent(20L, "student@library.org");
        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));

        Borrowing issued = buildBorrowing(101L, student, BorrowingStatus.ISSUED, new BigDecimal("10.00"), FinePaymentStatus.UNPAID);
        when(borrowingRepository.findByIdForUpdate(101L)).thenReturn(Optional.of(issued));
        assertThrows(InvalidBorrowingOperationException.class,
                () -> onlinePaymentService.createRazorpayOrder(101L, "student@library.org"));

        Borrowing overdue = buildBorrowing(102L, student, BorrowingStatus.OVERDUE, new BigDecimal("10.00"), FinePaymentStatus.UNPAID);
        when(borrowingRepository.findByIdForUpdate(102L)).thenReturn(Optional.of(overdue));
        assertThrows(InvalidBorrowingOperationException.class,
                () -> onlinePaymentService.createRazorpayOrder(102L, "student@library.org"));

        Borrowing noFine = buildBorrowing(103L, student, BorrowingStatus.RETURN_REQUESTED, BigDecimal.ZERO, FinePaymentStatus.NONE);
        noFine.setDueDate(LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(3));
        when(borrowingRepository.findByIdForUpdate(103L)).thenReturn(Optional.of(noFine));
        assertThrows(InvalidBorrowingOperationException.class,
                () -> onlinePaymentService.createRazorpayOrder(103L, "student@library.org"));

        Borrowing paid = buildBorrowing(104L, student, BorrowingStatus.RETURN_REQUESTED, new BigDecimal("15.00"), FinePaymentStatus.PAID);
        when(borrowingRepository.findByIdForUpdate(104L)).thenReturn(Optional.of(paid));
        assertThrows(InvalidBorrowingOperationException.class,
                () -> onlinePaymentService.createRazorpayOrder(104L, "student@library.org"));
    }

    @Test
    void createOrderRejectsLiveModeKeyWhenTestModeIsEnforced() {
        razorpayProperties.setKeyId("rzp_live_blocked");

        assertThrows(PaymentConfigurationException.class,
                () -> onlinePaymentService.createRazorpayOrder(100L, "student@library.org"));
    }

    @Test
    void verifyPaymentCapturesTransactionAndMarksFinePaidOnlyAfterServerVerification() {
        User student = buildStudent(20L, "student@library.org");
        Borrowing borrowing = buildBorrowing(
                100L, student, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.UNPAID
        );
        PaymentTransaction createdTx = new PaymentTransaction(
                borrowing, student, PaymentProvider.RAZORPAY, "order_test_100",
                1500L, new BigDecimal("15.00"), "INR", PaymentTransactionStatus.CREATED
        );
        createdTx.setId(500L);
        String validSignature = computeHmac("order_test_100|pay_test_999", TEST_KEY_SECRET);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_test_100"))
                .thenReturn(Optional.of(createdTx));
        when(paymentTransactionRepository.findByRazorpayPaymentId("pay_test_999")).thenReturn(Optional.empty());
        when(paymentTransactionRepository.existsByBorrowingIdAndStatus(100L, PaymentTransactionStatus.CAPTURED))
                .thenReturn(false);
        when(razorpayGatewayClient.fetchPayment("pay_test_999"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment(
                        "pay_test_999", "order_test_100", 1500L, "INR", "captured", "upi"
                ));
        when(paymentTransactionRepository.save(any(PaymentTransaction.class))).thenAnswer(inv -> inv.getArgument(0));
        when(borrowingRepository.save(any(Borrowing.class))).thenAnswer(inv -> inv.getArgument(0));

        PaymentTransactionResponse response = onlinePaymentService.verifyRazorpayPayment(
                new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_test_999", validSignature),
                "student@library.org"
        );

        assertEquals(PaymentTransactionStatus.CAPTURED, response.status());
        assertEquals("pay_test_999", response.razorpayPaymentId());
        assertEquals("upi", response.paymentMethod());
        assertNotNull(response.verifiedAt());
        assertEquals(FinePaymentStatus.PAID, borrowing.getFinePaymentStatus());

        // Duplicate retry with identical order + payment is idempotent
        PaymentTransactionResponse retryResponse = onlinePaymentService.verifyRazorpayPayment(
                new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_test_999", validSignature),
                "student@library.org"
        );
        assertEquals(PaymentTransactionStatus.CAPTURED, retryResponse.status());
        assertEquals("pay_test_999", retryResponse.razorpayPaymentId());
    }

    @Test
    void verifyPaymentRejectsInvalidSignatureAndDoesNotMarkPaid() {
        User student = buildStudent(20L, "student@library.org");
        Borrowing borrowing = buildBorrowing(
                100L, student, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.UNPAID
        );
        PaymentTransaction createdTx = new PaymentTransaction(
                borrowing, student, PaymentProvider.RAZORPAY, "order_test_100",
                1500L, new BigDecimal("15.00"), "INR", PaymentTransactionStatus.CREATED
        );
        createdTx.setId(500L);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_test_100"))
                .thenReturn(Optional.of(createdTx));

        assertThrows(InvalidPaymentVerificationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_test_999", "deadbeef_bad_sig"),
                        "student@library.org"
                ));

        assertEquals(FinePaymentStatus.UNPAID, borrowing.getFinePaymentStatus());
        verify(razorpayGatewayClient, never()).fetchPayment(anyString());
        verify(paymentTransactionRepository, never()).save(any());
    }

    @Test
    void verifyPaymentRejectsWrongOrderIdWrongAmountWrongCurrencyAndUncapturedPayment() {
        User student = buildStudent(20L, "student@library.org");
        Borrowing borrowing = buildBorrowing(
                100L, student, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.UNPAID
        );
        PaymentTransaction createdTx = new PaymentTransaction(
                borrowing, student, PaymentProvider.RAZORPAY, "order_test_100",
                1500L, new BigDecimal("15.00"), "INR", PaymentTransactionStatus.CREATED
        );
        createdTx.setId(500L);
        String validSignature = computeHmac("order_test_100|pay_test_999", TEST_KEY_SECRET);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_test_100"))
                .thenReturn(Optional.of(createdTx));
        when(paymentTransactionRepository.findByRazorpayPaymentId("pay_test_999")).thenReturn(Optional.empty());
        when(paymentTransactionRepository.existsByBorrowingIdAndStatus(100L, PaymentTransactionStatus.CAPTURED))
                .thenReturn(false);

        // Wrong gateway order_id
        when(razorpayGatewayClient.fetchPayment("pay_test_999"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment(
                        "pay_test_999", "order_other_999", 1500L, "INR", "captured", "upi"
                ));
        assertThrows(InvalidPaymentVerificationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_test_999", validSignature),
                        "student@library.org"
                ));

        // Wrong amount
        when(razorpayGatewayClient.fetchPayment("pay_test_999"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment(
                        "pay_test_999", "order_test_100", 500L, "INR", "captured", "upi"
                ));
        assertThrows(InvalidPaymentVerificationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_test_999", validSignature),
                        "student@library.org"
                ));

        // Wrong currency
        when(razorpayGatewayClient.fetchPayment("pay_test_999"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment(
                        "pay_test_999", "order_test_100", 1500L, "USD", "captured", "card"
                ));
        assertThrows(InvalidPaymentVerificationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_test_999", validSignature),
                        "student@library.org"
                ));

        // Uncaptured payment (e.g. failed or authorized)
        when(razorpayGatewayClient.fetchPayment("pay_test_999"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment(
                        "pay_test_999", "order_test_100", 1500L, "INR", "failed", "netbanking"
                ));
        assertThrows(InvalidPaymentVerificationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_test_999", validSignature),
                        "student@library.org"
                ));

        assertEquals(FinePaymentStatus.UNPAID, borrowing.getFinePaymentStatus());
        verify(paymentTransactionRepository, never()).save(any());
    }

    @Test
    void verifyPaymentRejectsOrderBelongingToAnotherBorrowing() {
        User student = buildStudent(20L, "student@library.org");
        Borrowing borrowingA = buildBorrowing(
                100L, student, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.UNPAID
        );
        Borrowing borrowingB = buildBorrowing(
                101L, student, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.UNPAID
        );
        PaymentTransaction orderForB = new PaymentTransaction(
                borrowingB, student, PaymentProvider.RAZORPAY, "order_for_101",
                1500L, new BigDecimal("15.00"), "INR", PaymentTransactionStatus.CREATED
        );
        orderForB.setId(502L);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowingA));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_for_101"))
                .thenReturn(Optional.of(orderForB));

        assertThrows(InvalidPaymentVerificationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, "order_for_101", "pay_test_999", "sig"),
                        "student@library.org"
                ));
    }

    @Test
    void verifyPaymentRejectsPaymentIdReplayAcrossOrders() {
        User student = buildStudent(20L, "student@library.org");
        Borrowing borrowing = buildBorrowing(
                100L, student, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.UNPAID
        );
        PaymentTransaction createdTx = new PaymentTransaction(
                borrowing, student, PaymentProvider.RAZORPAY, "order_test_100",
                1500L, new BigDecimal("15.00"), "INR", PaymentTransactionStatus.CREATED
        );
        createdTx.setId(500L);

        PaymentTransaction otherCaptured = new PaymentTransaction(
                borrowing, student, PaymentProvider.RAZORPAY, "order_other_99",
                1500L, new BigDecimal("15.00"), "INR", PaymentTransactionStatus.CAPTURED
        );
        otherCaptured.setId(498L);
        otherCaptured.setRazorpayPaymentId("pay_replayed_1");

        String validSigForReplay = computeHmac("order_test_100|pay_replayed_1", TEST_KEY_SECRET);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_test_100"))
                .thenReturn(Optional.of(createdTx));
        when(paymentTransactionRepository.findByRazorpayPaymentId("pay_replayed_1"))
                .thenReturn(Optional.of(otherCaptured));

        assertThrows(InvalidPaymentVerificationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_replayed_1", validSigForReplay),
                        "student@library.org"
                ));
        verify(razorpayGatewayClient, never()).fetchPayment(anyString());
    }

    @Test
    void verifyPaymentRejectsInvalidSignatureEvenOnCapturedIdempotentRetry() {
        User student = buildStudent(20L, "student@library.org");
        Borrowing borrowing = buildBorrowing(
                100L, student, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.PAID
        );
        PaymentTransaction capturedTx = new PaymentTransaction(
                borrowing, student, PaymentProvider.RAZORPAY, "order_test_100",
                1500L, new BigDecimal("15.00"), "INR", PaymentTransactionStatus.CAPTURED
        );
        capturedTx.setId(500L);
        capturedTx.setRazorpayPaymentId("pay_test_999");
        capturedTx.setVerifiedAt(Instant.now());

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_test_100"))
                .thenReturn(Optional.of(capturedTx));

        assertThrows(InvalidPaymentVerificationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_test_999", "forged_bad_sig"),
                        "student@library.org"
                ));
        verify(razorpayGatewayClient, never()).fetchPayment(anyString());
    }

    @Test
    void verifyPaymentAcceptsValidIdempotentRetryWithoutDuplicateGatewayCall() {
        User student = buildStudent(20L, "student@library.org");
        Borrowing borrowing = buildBorrowing(
                100L, student, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.PAID
        );
        PaymentTransaction capturedTx = new PaymentTransaction(
                borrowing, student, PaymentProvider.RAZORPAY, "order_test_100",
                1500L, new BigDecimal("15.00"), "INR", PaymentTransactionStatus.CAPTURED
        );
        capturedTx.setId(500L);
        capturedTx.setRazorpayPaymentId("pay_test_999");
        capturedTx.setPaymentMethod("upi");
        capturedTx.setVerifiedAt(Instant.now());
        String validSignature = computeHmac("order_test_100|pay_test_999", TEST_KEY_SECRET);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_test_100"))
                .thenReturn(Optional.of(capturedTx));

        PaymentTransactionResponse response = onlinePaymentService.verifyRazorpayPayment(
                new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_test_999", validSignature),
                "student@library.org"
        );

        assertEquals(PaymentTransactionStatus.CAPTURED, response.status());
        assertEquals("pay_test_999", response.razorpayPaymentId());
        verify(razorpayGatewayClient, never()).fetchPayment(anyString());
        verify(paymentTransactionRepository, never()).save(any());
        verify(borrowingRepository, never()).save(any());
    }

    @Test
    void verifyPaymentRejectsCancelledStaleOrderEvenWithValidSignature() {
        User student = buildStudent(20L, "student@library.org");
        Borrowing borrowing = buildBorrowing(
                100L, student, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.UNPAID
        );
        PaymentTransaction cancelledTx = new PaymentTransaction(
                borrowing, student, PaymentProvider.RAZORPAY, "order_stale_100",
                1000L, new BigDecimal("10.00"), "INR", PaymentTransactionStatus.CANCELLED
        );
        cancelledTx.setId(499L);
        String validSignature = computeHmac("order_stale_100|pay_stale_1", TEST_KEY_SECRET);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_stale_100"))
                .thenReturn(Optional.of(cancelledTx));

        assertThrows(InvalidPaymentVerificationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, "order_stale_100", "pay_stale_1", validSignature),
                        "student@library.org"
                ));

        assertEquals(FinePaymentStatus.UNPAID, borrowing.getFinePaymentStatus());
        verify(razorpayGatewayClient, never()).fetchPayment(anyString());
    }

    @Test
    void verifyPaymentRejectsDifferentStudent() {
        User owner = buildStudent(20L, "owner@library.org");
        User otherStudent = buildStudent(21L, "other@library.org");
        Borrowing borrowing = buildBorrowing(
                100L, owner, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.UNPAID
        );

        when(userRepository.findByEmailIgnoreCase("other@library.org")).thenReturn(Optional.of(otherStudent));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));

        assertThrows(AccessDeniedException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_test_999", "sig"),
                        "other@library.org"
                ));
        verify(razorpayGatewayClient, never()).fetchPayment(anyString());
    }

    @Test
    void verifyPaymentRejectsWhenFineWasAlreadySettledOffline() {
        User student = buildStudent(20L, "student@library.org");
        Borrowing borrowing = buildBorrowing(
                100L, student, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.PAID
        );
        PaymentTransaction createdTx = new PaymentTransaction(
                borrowing, student, PaymentProvider.RAZORPAY, "order_test_100",
                1500L, new BigDecimal("15.00"), "INR", PaymentTransactionStatus.CREATED
        );
        createdTx.setId(500L);
        String validSignature = computeHmac("order_test_100|pay_test_999", TEST_KEY_SECRET);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_test_100"))
                .thenReturn(Optional.of(createdTx));
        when(paymentTransactionRepository.findByRazorpayPaymentId("pay_test_999")).thenReturn(Optional.empty());

        assertThrows(InvalidBorrowingOperationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, "order_test_100", "pay_test_999", validSignature),
                        "student@library.org"
                ));
        verify(razorpayGatewayClient, never()).fetchPayment(anyString());
    }

    @Test
    void verifyPaymentSucceedsForLegacyReturnedUnpaidBorrowing() {
        User student = buildStudent(20L, "student@library.org");
        Borrowing legacyReturned = buildBorrowing(
                105L, student, BorrowingStatus.RETURNED,
                new BigDecimal("25.00"), FinePaymentStatus.UNPAID
        );
        PaymentTransaction createdTx = new PaymentTransaction(
                legacyReturned, student, PaymentProvider.RAZORPAY, "order_ret_105",
                2500L, new BigDecimal("25.00"), "INR", PaymentTransactionStatus.CREATED
        );
        createdTx.setId(505L);
        String validSignature = computeHmac("order_ret_105|pay_ret_105", TEST_KEY_SECRET);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(borrowingRepository.findByIdForUpdate(105L)).thenReturn(Optional.of(legacyReturned));
        when(paymentTransactionRepository.findByRazorpayOrderIdForUpdate("order_ret_105"))
                .thenReturn(Optional.of(createdTx));
        when(paymentTransactionRepository.findByRazorpayPaymentId("pay_ret_105")).thenReturn(Optional.empty());
        when(paymentTransactionRepository.existsByBorrowingIdAndStatus(105L, PaymentTransactionStatus.CAPTURED))
                .thenReturn(false);
        when(razorpayGatewayClient.fetchPayment("pay_ret_105"))
                .thenReturn(new RazorpayGatewayClient.RazorpayGatewayPayment(
                        "pay_ret_105", "order_ret_105", 2500L, "INR", "captured", "card"
                ));
        when(paymentTransactionRepository.save(any(PaymentTransaction.class))).thenAnswer(inv -> inv.getArgument(0));
        when(borrowingRepository.save(any(Borrowing.class))).thenAnswer(inv -> inv.getArgument(0));

        PaymentTransactionResponse response = onlinePaymentService.verifyRazorpayPayment(
                new VerifyRazorpayPaymentRequest(105L, "order_ret_105", "pay_ret_105", validSignature),
                "student@library.org"
        );

        assertEquals(PaymentTransactionStatus.CAPTURED, response.status());
        assertEquals(FinePaymentStatus.PAID, legacyReturned.getFinePaymentStatus());
    }

    @Test
    void serviceMethodsValidateNullAndInvalidInputsDefensively() {
        assertThrows(InvalidBorrowingOperationException.class,
                () -> onlinePaymentService.createRazorpayOrder(null, "student@library.org"));
        assertThrows(InvalidBorrowingOperationException.class,
                () -> onlinePaymentService.createRazorpayOrder(0L, "student@library.org"));
        assertThrows(InvalidPaymentVerificationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(null, "student@library.org"));
        assertThrows(InvalidPaymentVerificationException.class,
                () -> onlinePaymentService.verifyRazorpayPayment(
                        new VerifyRazorpayPaymentRequest(100L, " ", "pay_1", "sig"),
                        "student@library.org"
                ));
    }

    private User buildStudent(Long id, String email) {
        User student = new User("Rahul Sharma", email, "$2a$10$hash", UserRole.STUDENT);
        student.setId(id);
        return student;
    }

    private Borrowing buildBorrowing(
            Long id,
            User student,
            BorrowingStatus status,
            BigDecimal fineAmount,
            FinePaymentStatus paymentStatus
    ) {
        Book book = new Book("Clean Code", "Robert C. Martin", "978-0132350884", "Prentice Hall", "Software", 5, 4);
        book.setId(30L);
        User librarian = new User("Lib User", "lib@library.org", "$2a$10$hash", UserRole.LIBRARIAN);
        librarian.setId(10L);

        LocalDate istToday = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        Borrowing borrowing = new Borrowing(
                book,
                student,
                librarian,
                istToday.minusDays(20),
                istToday.minusDays(3),
                status
        );
        borrowing.setId(id);
        if (status == BorrowingStatus.RETURN_REQUESTED) {
            borrowing.setReturnRequestDate(istToday);
            borrowing.setFineCalculatedAt(Instant.now());
        } else if (status == BorrowingStatus.RETURNED) {
            borrowing.setReturnDate(istToday);
            borrowing.setFineCalculatedAt(Instant.now());
        }
        borrowing.setFineAmount(fineAmount);
        borrowing.setFinePaymentStatus(paymentStatus);
        return borrowing;
    }

    private String computeHmac(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
}
