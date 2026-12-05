package com.smartlibrary.backend.service;

import com.smartlibrary.backend.config.RazorpayProperties;
import com.smartlibrary.backend.dto.PaymentTransactionResponse;
import com.smartlibrary.backend.dto.RazorpayOrderResponse;
import com.smartlibrary.backend.dto.VerifyRazorpayPaymentRequest;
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
import com.smartlibrary.backend.exception.PaymentGatewayException;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.repository.BorrowingRepository;
import com.smartlibrary.backend.repository.PaymentTransactionRepository;
import com.smartlibrary.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Handles Razorpay online fine order creation and server-side payment verification.
 */
@Service
public class OnlinePaymentService {

    private static final String CURRENCY_INR = "INR";
    private static final int MAX_PAYMENT_METHOD_LENGTH = 50;

    private final BorrowingRepository borrowingRepository;
    private final UserRepository userRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final RazorpayGatewayClient razorpayGatewayClient;
    private final RazorpaySignatureVerifier signatureVerifier;
    private final RazorpayProperties razorpayProperties;
    private final BigDecimal dailyFineRate;
    private final ZoneId calculationZone;

    public OnlinePaymentService(
            BorrowingRepository borrowingRepository,
            UserRepository userRepository,
            PaymentTransactionRepository paymentTransactionRepository,
            RazorpayGatewayClient razorpayGatewayClient,
            RazorpaySignatureVerifier signatureVerifier,
            RazorpayProperties razorpayProperties
    ) {
        this(
                borrowingRepository,
                userRepository,
                paymentTransactionRepository,
                razorpayGatewayClient,
                signatureVerifier,
                razorpayProperties,
                FineCalculator.DEFAULT_DAILY_RATE,
                NotificationService.DEFAULT_TIMEZONE
        );
    }

    @Autowired
    public OnlinePaymentService(
            BorrowingRepository borrowingRepository,
            UserRepository userRepository,
            PaymentTransactionRepository paymentTransactionRepository,
            RazorpayGatewayClient razorpayGatewayClient,
            RazorpaySignatureVerifier signatureVerifier,
            RazorpayProperties razorpayProperties,
            @Value("${app.fines.daily-rate:5.00}") BigDecimal dailyFineRate,
            @Value("${app.notifications.timezone:Asia/Kolkata}") String timezone
    ) {
        this.borrowingRepository = borrowingRepository;
        this.userRepository = userRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.razorpayGatewayClient = razorpayGatewayClient;
        this.signatureVerifier = signatureVerifier;
        this.razorpayProperties = razorpayProperties;
        this.dailyFineRate = FineCalculator.normalizeDailyRate(dailyFineRate);
        this.calculationZone = resolveZone(timezone);
    }

    @Transactional
    public RazorpayOrderResponse createRazorpayOrder(Long borrowingId, String studentEmail) {
        if (borrowingId == null || borrowingId <= 0) {
            throw new InvalidBorrowingOperationException("Valid borrowing ID is required");
        }
        ensureRazorpayConfigured();
        User student = findAuthenticatedStudentOrThrow(studentEmail);

        Borrowing borrowing = borrowingRepository.findByIdForUpdate(borrowingId)
                .orElseThrow(() -> new ResourceNotFoundException("Borrowing record not found with id: " + borrowingId));

        verifyBorrowingOwnership(borrowing, student);
        syncAndValidatePayableFine(borrowing);

        BigDecimal amountInr = borrowing.getFineAmount().setScale(2, RoundingMode.HALF_UP);
        long amountPaise = toPaiseExact(amountInr);

        List<PaymentTransaction> pendingCreated = paymentTransactionRepository.findAllByBorrowingIdAndStatus(
                borrowing.getId(),
                PaymentTransactionStatus.CREATED
        );

        PaymentTransaction reusableOrder = selectReusableOrderAndCancelStale(pendingCreated, amountPaise);
        if (reusableOrder != null) {
            return toOrderResponse(reusableOrder, borrowing, student);
        }

        String receipt = buildReceipt(borrowing.getId());
        RazorpayGatewayClient.RazorpayGatewayOrder gatewayOrder = razorpayGatewayClient.createOrder(
                amountPaise,
                CURRENCY_INR,
                receipt,
                borrowing.getId(),
                student.getId()
        );

        if (gatewayOrder == null || isBlank(gatewayOrder.id())) {
            throw new PaymentGatewayException("Razorpay did not return a valid order ID");
        }
        if (gatewayOrder.amountPaise() == null || !gatewayOrder.amountPaise().equals(amountPaise)) {
            throw new PaymentGatewayException("Razorpay order amount mismatch");
        }
        if (!CURRENCY_INR.equalsIgnoreCase(gatewayOrder.currency())) {
            throw new PaymentGatewayException("Razorpay order currency mismatch");
        }

        PaymentTransaction transaction = new PaymentTransaction(
                borrowing,
                student,
                PaymentProvider.RAZORPAY,
                gatewayOrder.id().trim(),
                amountPaise,
                amountInr,
                CURRENCY_INR,
                PaymentTransactionStatus.CREATED
        );
        PaymentTransaction saved = paymentTransactionRepository.save(transaction);
        return toOrderResponse(saved, borrowing, student);
    }

    @Transactional
    public PaymentTransactionResponse verifyRazorpayPayment(
            VerifyRazorpayPaymentRequest request,
            String studentEmail
    ) {
        if (request == null) {
            throw new InvalidPaymentVerificationException("Payment verification request is required");
        }
        if (request.borrowingId() == null || request.borrowingId() <= 0) {
            throw new InvalidPaymentVerificationException("Valid borrowing ID is required");
        }
        if (isBlank(request.razorpayOrderId())
                || isBlank(request.razorpayPaymentId())
                || isBlank(request.razorpaySignature())) {
            throw new InvalidPaymentVerificationException(
                    "Razorpay order ID, payment ID, and signature are required");
        }

        ensureRazorpayConfigured();
        User student = findAuthenticatedStudentOrThrow(studentEmail);

        String orderId = request.razorpayOrderId().trim();
        String paymentId = request.razorpayPaymentId().trim();
        String signature = request.razorpaySignature().trim();

        // Always lock Borrowing before PaymentTransaction to preserve deterministic lock order.
        Borrowing borrowing = borrowingRepository.findByIdForUpdate(request.borrowingId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Borrowing record not found with id: " + request.borrowingId()));

        verifyBorrowingOwnership(borrowing, student);

        PaymentTransaction transaction = paymentTransactionRepository.findByRazorpayOrderIdForUpdate(orderId)
                .orElseThrow(() -> new InvalidPaymentVerificationException(
                        "Razorpay order not found: " + orderId));

        if (!transaction.getBorrowing().getId().equals(borrowing.getId())) {
            throw new InvalidPaymentVerificationException(
                    "Razorpay order does not belong to borrowing record " + borrowing.getId());
        }
        if (!transaction.getStudent().getId().equals(student.getId())) {
            throw new AccessDeniedException("Students can only verify their own payments");
        }
        if (transaction.getProvider() != PaymentProvider.RAZORPAY) {
            throw new InvalidPaymentVerificationException("Unsupported payment provider for online verification");
        }

        if (!signatureVerifier.isValidCheckoutSignature(
                orderId, paymentId, signature, razorpayProperties.getKeySecret())) {
            throw new InvalidPaymentVerificationException("Invalid Razorpay payment signature");
        }

        // Idempotent retry handling when this exact order + payment was already verified and captured.
        if (transaction.getStatus() == PaymentTransactionStatus.CAPTURED) {
            if (paymentId.equals(transaction.getRazorpayPaymentId())
                    && borrowing.getFinePaymentStatus() == FinePaymentStatus.PAID) {
                return PaymentTransactionResponse.from(transaction);
            }
            throw new InvalidPaymentVerificationException(
                    "Razorpay order has already been captured with another payment");
        }

        if (transaction.getStatus() != PaymentTransactionStatus.CREATED) {
            throw new InvalidPaymentVerificationException(
                    "Razorpay order is stale or closed (status: " + transaction.getStatus() + ")");
        }

        Optional<PaymentTransaction> existingPayment = paymentTransactionRepository.findByRazorpayPaymentId(paymentId);
        if (existingPayment.isPresent() && !existingPayment.get().getId().equals(transaction.getId())) {
            throw new InvalidPaymentVerificationException("Razorpay payment ID has already been processed");
        }

        syncAndValidatePayableFine(borrowing);
        long currentFinePaise = toPaiseExact(borrowing.getFineAmount());
        if (!transaction.getAmountPaise().equals(currentFinePaise)) {
            throw new InvalidPaymentVerificationException(
                    "Razorpay order amount is stale and does not match the current fine");
        }

        RazorpayGatewayClient.RazorpayGatewayPayment gatewayPayment = razorpayGatewayClient.fetchPayment(paymentId);
        validateGatewayPayment(gatewayPayment, orderId, paymentId, transaction.getAmountPaise());

        Instant now = Instant.now();
        transaction.setRazorpayPaymentId(paymentId);
        transaction.setPaymentMethod(normalizePaymentMethod(gatewayPayment.method()));
        transaction.setStatus(PaymentTransactionStatus.CAPTURED);
        transaction.setFailureReason(null);
        transaction.setVerifiedAt(now);
        PaymentTransaction savedTransaction = paymentTransactionRepository.save(transaction);

        borrowing.setFinePaymentStatus(FinePaymentStatus.PAID);
        if (borrowing.getFineCalculatedAt() == null) {
            borrowing.setFineCalculatedAt(now);
        }
        borrowingRepository.save(borrowing);

        return PaymentTransactionResponse.from(savedTransaction);
    }

    private void ensureRazorpayConfigured() {
        if (!razorpayProperties.isConfigured()) {
            throw new PaymentConfigurationException("Razorpay online payment is not configured on the backend");
        }
        if (razorpayProperties.isTestModeOnly() && !razorpayProperties.isTestKey()) {
            throw new PaymentConfigurationException("Razorpay must remain in Test Mode (rzp_test_ key required)");
        }
    }

    private User findAuthenticatedStudentOrThrow(String email) {
        if (isBlank(email)) {
            throw new AccessDeniedException("Authenticated user email is required");
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with email: " + normalizedEmail));
        if (user.getRole() != UserRole.STUDENT) {
            throw new AccessDeniedException("Only STUDENT accounts can pay fines online");
        }
        return user;
    }

    private void verifyBorrowingOwnership(Borrowing borrowing, User student) {
        if (!borrowing.getStudent().getId().equals(student.getId())) {
            throw new AccessDeniedException("Students can only pay fines for their own borrowing records");
        }
    }

    private void syncAndValidatePayableFine(Borrowing borrowing) {
        BorrowingStatus status = borrowing.getStatus();
        if (status != BorrowingStatus.RETURN_REQUESTED && status != BorrowingStatus.RETURNED) {
            throw new InvalidBorrowingOperationException(
                    "Online fine payment is only allowed after submitting a return request (RETURN_REQUESTED) or for returned books with unpaid fines");
        }

        if (FineCalculator.applyFineIfNeeded(borrowing, currentDate(), dailyFineRate)) {
            borrowingRepository.save(borrowing);
        }

        if (borrowing.getFinePaymentStatus() == FinePaymentStatus.PAID
                || paymentTransactionRepository.existsByBorrowingIdAndStatus(
                borrowing.getId(), PaymentTransactionStatus.CAPTURED)) {
            throw new InvalidBorrowingOperationException(
                    "Fine for borrowing record " + borrowing.getId() + " is already paid");
        }

        if (borrowing.getFinePaymentStatus() != FinePaymentStatus.UNPAID
                || borrowing.getFineAmount() == null
                || borrowing.getFineAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidBorrowingOperationException(
                    "No unpaid fine exists for borrowing record " + borrowing.getId());
        }
    }

    private PaymentTransaction selectReusableOrderAndCancelStale(
            List<PaymentTransaction> pendingCreated,
            long targetAmountPaise
    ) {
        PaymentTransaction reusable = null;
        for (PaymentTransaction existing : pendingCreated) {
            boolean matchesAmount = existing.getProvider() == PaymentProvider.RAZORPAY
                    && existing.getAmountPaise() != null
                    && existing.getAmountPaise().equals(targetAmountPaise)
                    && CURRENCY_INR.equalsIgnoreCase(existing.getCurrency())
                    && !isBlank(existing.getRazorpayOrderId());

            if (matchesAmount && reusable == null) {
                reusable = existing;
            } else {
                existing.setStatus(PaymentTransactionStatus.CANCELLED);
                existing.setFailureReason("Superseded by updated fine order");
                paymentTransactionRepository.save(existing);
            }
        }
        return reusable;
    }

    private void validateGatewayPayment(
            RazorpayGatewayClient.RazorpayGatewayPayment gatewayPayment,
            String expectedOrderId,
            String expectedPaymentId,
            Long expectedAmountPaise
    ) {
        if (gatewayPayment == null) {
            throw new InvalidPaymentVerificationException("Unable to verify payment details with Razorpay");
        }
        if (!expectedPaymentId.equals(gatewayPayment.id())) {
            throw new InvalidPaymentVerificationException("Razorpay payment ID mismatch");
        }
        if (!expectedOrderId.equals(gatewayPayment.orderId())) {
            throw new InvalidPaymentVerificationException("Razorpay payment does not belong to order " + expectedOrderId);
        }
        if (!CURRENCY_INR.equalsIgnoreCase(gatewayPayment.currency())) {
            throw new InvalidPaymentVerificationException("Invalid Razorpay payment currency: expected INR");
        }
        if (gatewayPayment.amountPaise() == null || !gatewayPayment.amountPaise().equals(expectedAmountPaise)) {
            throw new InvalidPaymentVerificationException("Razorpay payment amount mismatch");
        }
        if (!"captured".equalsIgnoreCase(gatewayPayment.status())) {
            throw new InvalidPaymentVerificationException(
                    "Payment is not captured in Razorpay (status: " + gatewayPayment.status() + ")");
        }
    }

    private RazorpayOrderResponse toOrderResponse(
            PaymentTransaction transaction,
            Borrowing borrowing,
            User student
    ) {
        return new RazorpayOrderResponse(
                transaction.getId(),
                borrowing.getId(),
                transaction.getRazorpayOrderId(),
                razorpayProperties.getKeyId(),
                transaction.getAmountPaise(),
                transaction.getAmountInr(),
                transaction.getCurrency(),
                student.getFullName(),
                student.getEmail(),
                borrowing.getBook().getTitle(),
                transaction.getStatus()
        );
    }

    private long toPaiseExact(BigDecimal amountInr) {
        return amountInr.setScale(2, RoundingMode.HALF_UP)
                .movePointRight(2)
                .longValueExact();
    }

    private String buildReceipt(Long borrowingId) {
        String receipt = "lib_br_" + borrowingId + "_" + System.currentTimeMillis();
        return receipt.length() > 40 ? receipt.substring(0, 40) : receipt;
    }

    private String normalizePaymentMethod(String method) {
        if (isBlank(method)) {
            return null;
        }
        String trimmed = method.trim().toLowerCase(Locale.ROOT);
        return trimmed.length() > MAX_PAYMENT_METHOD_LENGTH
                ? trimmed.substring(0, MAX_PAYMENT_METHOD_LENGTH)
                : trimmed;
    }

    private LocalDate currentDate() {
        return LocalDate.now(calculationZone);
    }

    private static ZoneId resolveZone(String timezone) {
        if (timezone == null || timezone.trim().isEmpty()) {
            return ZoneId.of(NotificationService.DEFAULT_TIMEZONE);
        }
        return ZoneId.of(timezone.trim());
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
