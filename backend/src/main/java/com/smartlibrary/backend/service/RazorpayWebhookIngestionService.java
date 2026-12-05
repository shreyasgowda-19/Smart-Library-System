package com.smartlibrary.backend.service;

import com.smartlibrary.backend.config.RazorpayProperties;
import com.smartlibrary.backend.dto.WebhookAckResponse;
import com.smartlibrary.backend.exception.InvalidPaymentVerificationException;
import com.smartlibrary.backend.exception.InvalidWebhookSignatureException;
import com.smartlibrary.backend.exception.PayloadTooLargeException;
import com.smartlibrary.backend.exception.PaymentConfigurationException;
import com.smartlibrary.backend.repository.PaymentWebhookEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Fast, privacy-preserving Razorpay webhook inbox ingestion service.
 * Enforces raw payload byte limits and raw-byte HMAC-SHA256 verification before JSON parsing.
 */
@Service
public class RazorpayWebhookIngestionService {

    private static final Logger log = LoggerFactory.getLogger(RazorpayWebhookIngestionService.class);

    private static final int MAX_EVENT_ID_LENGTH = 100;
    private static final int MAX_EVENT_TYPE_LENGTH = 60;

    private static final Pattern EMAIL_OR_VPA_PATTERN =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+");
    private static final Pattern GROUPED_DIGITS_PATTERN =
            Pattern.compile("(?<![A-Za-z0-9_])(?:\\+\\s*)?\\d(?:[\\s()-]*\\d){5,}(?![A-Za-z0-9_])");
    private static final Pattern MULTI_WHITESPACE_PATTERN =
            Pattern.compile("\\s+");

    private final RazorpayProperties razorpayProperties;
    private final RazorpaySignatureVerifier signatureVerifier;
    private final PaymentWebhookEventRepository paymentWebhookEventRepository;
    private final ObjectMapper objectMapper;

    public RazorpayWebhookIngestionService(
            RazorpayProperties razorpayProperties,
            RazorpaySignatureVerifier signatureVerifier,
            PaymentWebhookEventRepository paymentWebhookEventRepository,
            ObjectMapper objectMapper
    ) {
        this.razorpayProperties = razorpayProperties;
        this.signatureVerifier = signatureVerifier;
        this.paymentWebhookEventRepository = paymentWebhookEventRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public WebhookAckResponse ingestWebhook(
            byte[] rawPayload,
            String signatureHeader,
            String eventIdHeader
    ) {
        if (rawPayload == null || rawPayload.length == 0) {
            throw new InvalidPaymentVerificationException("Webhook request body is required");
        }

        int maxBytes = razorpayProperties.getWebhookMaxPayloadBytes();
        if (rawPayload.length > maxBytes) {
            throw new PayloadTooLargeException(
                    "Webhook payload exceeds maximum allowed size of " + maxBytes + " bytes");
        }

        if (!razorpayProperties.isWebhookConfigured()) {
            throw new PaymentConfigurationException(
                    "Razorpay webhook verification is not configured on the backend");
        }

        if (!signatureVerifier.isValidWebhookSignature(
                rawPayload, signatureHeader, razorpayProperties.getWebhookSecret())) {
            throw new InvalidWebhookSignatureException("Invalid Razorpay webhook signature");
        }

        ParsedWebhookPayload parsed = parseStructuredFields(rawPayload, eventIdHeader);
        Instant now = Instant.now();

        int inserted = paymentWebhookEventRepository.insertIfAbsent(
                parsed.eventId(),
                parsed.payloadDigest(),
                parsed.eventType(),
                parsed.razorpayOrderId(),
                parsed.razorpayPaymentId(),
                parsed.payloadAmountPaise(),
                parsed.payloadCurrency(),
                parsed.payloadMethod(),
                parsed.payloadErrorCode(),
                parsed.sanitizedErrorReason(),
                parsed.eventOccurredAt(),
                now
        );

        boolean duplicate = inserted == 0;
        String canonicalEventId = parsed.eventId();
        if (duplicate) {
            canonicalEventId = paymentWebhookEventRepository.findByEventId(parsed.eventId())
                    .or(() -> paymentWebhookEventRepository.findByPayloadDigest(parsed.payloadDigest()))
                    .map(existing -> existing.getEventId())
                    .orElse(parsed.eventId());
        }

        log.info("Accepted Razorpay webhook eventId={} eventType={} duplicate={}",
                canonicalEventId, parsed.eventType(), duplicate);

        return new WebhookAckResponse(
                canonicalEventId,
                duplicate,
                duplicate ? "DUPLICATE" : "ACCEPTED"
        );
    }

    private ParsedWebhookPayload parseStructuredFields(byte[] rawPayload, String eventIdHeader) {
        JsonNode root;
        try {
            root = objectMapper.readTree(rawPayload);
        } catch (JacksonException ex) {
            throw new InvalidPaymentVerificationException("Invalid Razorpay webhook JSON payload");
        }

        if (root == null || !root.isObject()) {
            throw new InvalidPaymentVerificationException("Invalid Razorpay webhook JSON payload");
        }

        String bodyEventId = validateEventIdOrNull(textOrNull(root.get("id")), "body");
        String headerEventId = validateEventIdOrNull(trimToNull(eventIdHeader), "header");

        if (bodyEventId != null && headerEventId != null && !bodyEventId.equals(headerEventId)) {
            throw new InvalidPaymentVerificationException(
                    "Conflicting Razorpay webhook event ID between body and header");
        }

        String eventId = bodyEventId != null ? bodyEventId : headerEventId;
        if (isBlank(eventId)) {
            throw new InvalidPaymentVerificationException("Missing or invalid Razorpay webhook event ID");
        }

        String payloadDigest = computeBodySha256Hex(rawPayload);

        String eventType = truncate(textOrNull(root.get("event")), MAX_EVENT_TYPE_LENGTH);
        if (isBlank(eventType)) {
            throw new InvalidPaymentVerificationException("Missing Razorpay webhook event type");
        }

        JsonNode payloadNode = root.path("payload");
        JsonNode paymentEntity = payloadNode.path("payment").path("entity");
        JsonNode orderEntity = payloadNode.path("order").path("entity");

        String orderId = truncate(
                firstNonBlank(textOrNull(paymentEntity.get("order_id")), textOrNull(orderEntity.get("id"))),
                100
        );
        String paymentId = truncate(textOrNull(paymentEntity.get("id")), 100);

        Long amountPaise = positiveLongOrNull(paymentEntity.get("amount"));
        if (amountPaise == null) {
            amountPaise = positiveLongOrNull(orderEntity.get("amount"));
        }

        String rawCurrency = firstNonBlank(
                textOrNull(paymentEntity.get("currency")),
                textOrNull(orderEntity.get("currency"))
        );
        String currency = rawCurrency != null ? truncate(rawCurrency.toUpperCase(Locale.ROOT), 10) : null;

        String rawMethod = textOrNull(paymentEntity.get("method"));
        String method = rawMethod != null ? truncate(rawMethod.toLowerCase(Locale.ROOT), 50) : null;

        String errorCode = truncate(textOrNull(paymentEntity.get("error_code")), 100);
        String sanitizedReason = sanitizeErrorReason(
                textOrNull(paymentEntity.get("error_description")),
                textOrNull(paymentEntity.get("error_reason")),
                textOrNull(paymentEntity.get("error_step"))
        );

        Instant occurredAt = epochSecondsOrNull(root.get("created_at"));

        return new ParsedWebhookPayload(
                eventId,
                payloadDigest,
                eventType,
                orderId,
                paymentId,
                amountPaise,
                currency,
                method,
                errorCode,
                sanitizedReason,
                occurredAt
        );
    }

    static String sanitizeErrorReason(String description, String reason, String step) {
        StringBuilder combined = new StringBuilder();
        appendIfPresent(combined, description);
        appendIfPresent(combined, reason != null ? "reason=" + reason : null);
        appendIfPresent(combined, step != null ? "step=" + step : null);

        if (combined.isEmpty()) {
            return null;
        }
        String scrubbed = EMAIL_OR_VPA_PATTERN.matcher(combined.toString()).replaceAll("[redacted]");
        scrubbed = GROUPED_DIGITS_PATTERN.matcher(scrubbed).replaceAll("[redacted]");
        scrubbed = MULTI_WHITESPACE_PATTERN.matcher(scrubbed).replaceAll(" ").trim();
        return truncate(scrubbed, 500);
    }

    static String computeBodySha256Hex(byte[] rawPayload) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawPayload);
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private static String validateEventIdOrNull(String candidate, String source) {
        if (candidate == null) {
            return null;
        }
        if (candidate.length() > MAX_EVENT_ID_LENGTH || containsControlChars(candidate)) {
            throw new InvalidPaymentVerificationException("Invalid Razorpay webhook event ID in " + source);
        }
        return candidate;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static boolean containsControlChars(String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isISOControl(ch)) {
                return true;
            }
        }
        return false;
    }

    private static void appendIfPresent(StringBuilder sb, String value) {
        if (value == null || value.trim().isEmpty()) {
            return;
        }
        if (!sb.isEmpty()) {
            sb.append(" | ");
        }
        sb.append(value.trim());
    }

    private static String textOrNull(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        String value = node.asString(null);
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Long positiveLongOrNull(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode() || !node.isNumber()) {
            return null;
        }
        long val = node.asLong();
        return val > 0 ? val : null;
    }

    private static Instant epochSecondsOrNull(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode() || !node.isNumber()) {
            return null;
        }
        long epochSeconds = node.asLong();
        return epochSeconds > 0 ? Instant.ofEpochSecond(epochSeconds) : null;
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (!isBlank(primary)) {
            return primary.trim();
        }
        return !isBlank(fallback) ? fallback.trim() : null;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private record ParsedWebhookPayload(
            String eventId,
            String payloadDigest,
            String eventType,
            String razorpayOrderId,
            String razorpayPaymentId,
            Long payloadAmountPaise,
            String payloadCurrency,
            String payloadMethod,
            String payloadErrorCode,
            String sanitizedErrorReason,
            Instant eventOccurredAt
    ) {
    }
}
