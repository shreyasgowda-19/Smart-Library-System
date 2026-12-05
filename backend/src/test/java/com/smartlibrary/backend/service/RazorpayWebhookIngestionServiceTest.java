package com.smartlibrary.backend.service;

import com.smartlibrary.backend.config.RazorpayProperties;
import com.smartlibrary.backend.dto.WebhookAckResponse;
import com.smartlibrary.backend.entity.PaymentWebhookEvent;
import com.smartlibrary.backend.exception.InvalidPaymentVerificationException;
import com.smartlibrary.backend.exception.InvalidWebhookSignatureException;
import com.smartlibrary.backend.exception.PayloadTooLargeException;
import com.smartlibrary.backend.repository.PaymentWebhookEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RazorpayWebhookIngestionServiceTest {

    private static final String WEBHOOK_SECRET = "whsec_test_secret_12345";

    @Mock
    private PaymentWebhookEventRepository paymentWebhookEventRepository;

    private RazorpayProperties razorpayProperties;
    private RazorpaySignatureVerifier signatureVerifier;
    private ObjectMapper objectMapper;
    private RazorpayWebhookIngestionService ingestionService;

    @BeforeEach
    void setUp() {
        razorpayProperties = new RazorpayProperties();
        razorpayProperties.setWebhookSecret(WEBHOOK_SECRET);
        razorpayProperties.setWebhookMaxPayloadBytes(65_536);

        signatureVerifier = new RazorpaySignatureVerifier();
        objectMapper = JsonMapper.builder().build();
        ingestionService = new RazorpayWebhookIngestionService(
                razorpayProperties,
                signatureVerifier,
                paymentWebhookEventRepository,
                objectMapper
        );
    }

    @Test
    void verifiesRawBytesBeforeParsingAndPersistsSanitizedStructuredFieldsOnly() throws Exception {
        String rawJson = """
                {
                  "event": "payment.failed",
                  "created_at": 1760000000,
                  "payload": {
                    "payment": {
                      "entity": {
                        "id": "pay_fail_001",
                        "order_id": "order_100",
                        "amount": 2500,
                        "currency": "inr",
                        "method": "UPI",
                        "email": "student@example.com",
                        "contact": "+919876543210",
                        "vpa": "student@okaxis",
                        "error_code": "BAD_REQUEST_ERROR",
                        "error_description": "UPI collect expired for student@okaxis and phone 9876543210",
                        "error_reason": "payment_timed_out",
                        "error_step": "payment_authentication"
                      }
                    }
                  }
                }
                """;
        byte[] rawBytes = rawJson.getBytes(StandardCharsets.UTF_8);
        String validSignature = hmacSha256Hex(rawBytes, WEBHOOK_SECRET);
        String expectedDigest = RazorpayWebhookIngestionService.computeBodySha256Hex(rawBytes);

        when(paymentWebhookEventRepository.insertIfAbsent(
                eq("evt_001"), eq(expectedDigest), eq("payment.failed"), eq("order_100"), eq("pay_fail_001"),
                eq(2500L), eq("INR"), eq("upi"), eq("BAD_REQUEST_ERROR"),
                any(), any(Instant.class), any(Instant.class)))
                .thenReturn(1);

        WebhookAckResponse ack = ingestionService.ingestWebhook(rawBytes, validSignature, "evt_001");

        assertThat(ack.eventId()).isEqualTo("evt_001");
        assertThat(ack.duplicate()).isFalse();
        assertThat(ack.status()).isEqualTo("ACCEPTED");

        ArgumentCaptor<String> reasonCaptor = ArgumentCaptor.forClass(String.class);
        verify(paymentWebhookEventRepository).insertIfAbsent(
                eq("evt_001"), eq(expectedDigest), eq("payment.failed"), eq("order_100"), eq("pay_fail_001"),
                eq(2500L), eq("INR"), eq("upi"), eq("BAD_REQUEST_ERROR"),
                reasonCaptor.capture(), eq(Instant.ofEpochSecond(1760000000L)), any(Instant.class));

        String sanitized = reasonCaptor.getValue();
        assertThat(sanitized).doesNotContain("student@okaxis");
        assertThat(sanitized).doesNotContain("9876543210");
        assertThat(sanitized).contains("[redacted]");
        assertThat(sanitized).contains("payment_timed_out");
    }

    @Test
    void rejectsPayloadWhoseRawBytesDifferEvenIfWhitespaceOnly() throws Exception {
        byte[] original = "{\"event\":\"payment.captured\"}".getBytes(StandardCharsets.UTF_8);
        byte[] alteredWhitespace = "{ \"event\": \"payment.captured\" }".getBytes(StandardCharsets.UTF_8);
        String signatureForOriginal = hmacSha256Hex(original, WEBHOOK_SECRET);

        assertThatThrownBy(() -> ingestionService.ingestWebhook(alteredWhitespace, signatureForOriginal, "evt_002"))
                .isInstanceOf(InvalidWebhookSignatureException.class);

        verifyNoInteractions(paymentWebhookEventRepository);
    }

    @Test
    void rejectsMalformedJsonAfterSignatureVerificationAndNeverPersists() throws Exception {
        byte[] malformedBytes = "{not-valid-json".getBytes(StandardCharsets.UTF_8);
        String validSignature = hmacSha256Hex(malformedBytes, WEBHOOK_SECRET);

        assertThatThrownBy(() -> ingestionService.ingestWebhook(malformedBytes, validSignature, "evt_bad_json"))
                .isInstanceOf(InvalidPaymentVerificationException.class);

        verifyNoInteractions(paymentWebhookEventRepository);
    }

    @Test
    void rejectsOversizedPayloadBeforeSignatureCheckOrJsonParsing() {
        byte[] oversized = new byte[65_537];

        assertThatThrownBy(() -> ingestionService.ingestWebhook(oversized, "invalid_sig", "evt_huge"))
                .isInstanceOf(PayloadTooLargeException.class);

        verifyNoInteractions(paymentWebhookEventRepository);
    }

    @Test
    void returnsDuplicateAcknowledgementWhenSameSignedBodyReplayedWithDifferentHeader() throws Exception {
        byte[] raw = "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_1\",\"order_id\":\"order_1\",\"amount\":1500,\"currency\":\"INR\",\"method\":\"upi\"}}}}".getBytes(StandardCharsets.UTF_8);
        String sig = hmacSha256Hex(raw, WEBHOOK_SECRET);
        String expectedDigest = RazorpayWebhookIngestionService.computeBodySha256Hex(raw);

        PaymentWebhookEvent persistedOriginal = new PaymentWebhookEvent();
        persistedOriginal.setEventId("evt_first");
        persistedOriginal.setPayloadDigest(expectedDigest);

        when(paymentWebhookEventRepository.insertIfAbsent(
                eq("evt_first"), eq(expectedDigest), eq("payment.captured"), eq("order_1"), eq("pay_1"),
                eq(1500L), eq("INR"), eq("upi"), any(), any(), any(), any(Instant.class)))
                .thenReturn(1);
        when(paymentWebhookEventRepository.insertIfAbsent(
                eq("evt_replayed_header"), eq(expectedDigest), eq("payment.captured"), eq("order_1"), eq("pay_1"),
                eq(1500L), eq("INR"), eq("upi"), any(), any(), any(), any(Instant.class)))
                .thenReturn(0);
        when(paymentWebhookEventRepository.findByEventId("evt_replayed_header")).thenReturn(Optional.empty());
        when(paymentWebhookEventRepository.findByPayloadDigest(expectedDigest)).thenReturn(Optional.of(persistedOriginal));

        WebhookAckResponse first = ingestionService.ingestWebhook(raw, sig, "evt_first");
        WebhookAckResponse replay = ingestionService.ingestWebhook(raw, sig, "evt_replayed_header");

        assertThat(first.duplicate()).isFalse();
        assertThat(first.eventId()).isEqualTo("evt_first");
        assertThat(replay.duplicate()).isTrue();
        assertThat(replay.status()).isEqualTo("DUPLICATE");
        assertThat(replay.eventId()).isEqualTo("evt_first");
    }

    @Test
    void returnsDuplicateAcknowledgementWhenSameEventIdUsedWithDifferentBody() throws Exception {
        byte[] body1 = "{\"id\":\"evt_same\",\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_1\",\"order_id\":\"order_1\"}}}}".getBytes(StandardCharsets.UTF_8);
        byte[] body2 = "{\"id\":\"evt_same\",\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_2\",\"order_id\":\"order_1\"}}}}".getBytes(StandardCharsets.UTF_8);
        String digest1 = RazorpayWebhookIngestionService.computeBodySha256Hex(body1);
        String digest2 = RazorpayWebhookIngestionService.computeBodySha256Hex(body2);

        PaymentWebhookEvent existing = new PaymentWebhookEvent();
        existing.setEventId("evt_same");
        existing.setPayloadDigest(digest1);

        when(paymentWebhookEventRepository.insertIfAbsent(
                eq("evt_same"), eq(digest1), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(1);
        when(paymentWebhookEventRepository.insertIfAbsent(
                eq("evt_same"), eq(digest2), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(0);
        when(paymentWebhookEventRepository.findByEventId("evt_same")).thenReturn(Optional.of(existing));

        WebhookAckResponse first = ingestionService.ingestWebhook(body1, hmacSha256Hex(body1, WEBHOOK_SECRET), "evt_same");
        WebhookAckResponse second = ingestionService.ingestWebhook(body2, hmacSha256Hex(body2, WEBHOOK_SECRET), "evt_same");

        assertThat(first.duplicate()).isFalse();
        assertThat(second.duplicate()).isTrue();
        assertThat(second.status()).isEqualTo("DUPLICATE");
        assertThat(second.eventId()).isEqualTo("evt_same");
    }

    @Test
    void acceptsDifferentEventIdsAndDifferentBodiesIndependently() throws Exception {
        byte[] body1 = "{\"id\":\"evt_a\",\"event\":\"payment.failed\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_a\",\"order_id\":\"order_1\"}}}}".getBytes(StandardCharsets.UTF_8);
        byte[] body2 = "{\"id\":\"evt_b\",\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_b\",\"order_id\":\"order_1\"}}}}".getBytes(StandardCharsets.UTF_8);

        when(paymentWebhookEventRepository.insertIfAbsent(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(1);

        WebhookAckResponse ack1 = ingestionService.ingestWebhook(body1, hmacSha256Hex(body1, WEBHOOK_SECRET), "evt_a");
        WebhookAckResponse ack2 = ingestionService.ingestWebhook(body2, hmacSha256Hex(body2, WEBHOOK_SECRET), "evt_b");

        assertThat(ack1.duplicate()).isFalse();
        assertThat(ack1.eventId()).isEqualTo("evt_a");
        assertThat(ack2.duplicate()).isFalse();
        assertThat(ack2.eventId()).isEqualTo("evt_b");
    }

    @Test
    void rejectsConflictingHeaderEventIdWhenSignedBodyDefinesEventId() throws Exception {
        byte[] body = "{\"id\":\"evt_signed_body\",\"event\":\"payment.captured\"}".getBytes(StandardCharsets.UTF_8);
        String sig = hmacSha256Hex(body, WEBHOOK_SECRET);

        assertThatThrownBy(() -> ingestionService.ingestWebhook(body, sig, "evt_spoofed_header"))
                .isInstanceOf(InvalidPaymentVerificationException.class)
                .hasMessageContaining("Conflicting");

        verifyNoInteractions(paymentWebhookEventRepository);
    }

    @Test
    void truncatesEventTypeTo60CharsAndRedactsGroupedPhoneNumbers() throws Exception {
        String longEventType = "payment." + "a".repeat(80);
        String rawJson = """
                {
                  "event": "%s",
                  "payload": {
                    "payment": {
                      "entity": {
                        "id": "pay_grp_1",
                        "order_id": "order_1",
                        "error_description": "Failed for +91 98765-43210, alt (080) 4123-5678 and 98765 43210 on order 1500",
                        "error_reason": "bank_error"
                      }
                    }
                  }
                }
                """.formatted(longEventType);
        byte[] rawBytes = rawJson.getBytes(StandardCharsets.UTF_8);
        String sig = hmacSha256Hex(rawBytes, WEBHOOK_SECRET);

        when(paymentWebhookEventRepository.insertIfAbsent(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(1);

        ingestionService.ingestWebhook(rawBytes, sig, "evt_long_type");

        ArgumentCaptor<String> eventTypeCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> reasonCaptor = ArgumentCaptor.forClass(String.class);
        verify(paymentWebhookEventRepository).insertIfAbsent(
                eq("evt_long_type"), any(), eventTypeCaptor.capture(), eq("order_1"), eq("pay_grp_1"),
                any(), any(), any(), any(), reasonCaptor.capture(), any(), any());

        assertThat(eventTypeCaptor.getValue()).hasSize(60);
        String sanitized = reasonCaptor.getValue();
        assertThat(sanitized).doesNotContain("98765-43210");
        assertThat(sanitized).doesNotContain("4123-5678");
        assertThat(sanitized).doesNotContain("98765 43210");
        assertThat(sanitized).contains("[redacted]");
        assertThat(sanitized).contains("1500");
    }

    private String hmacSha256Hex(byte[] rawBytes, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(rawBytes));
    }
}
