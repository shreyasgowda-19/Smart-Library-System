package com.smartlibrary.backend.service;

import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Verifies Razorpay HMAC-SHA256 signatures using constant-time byte comparison.
 */
@Component
public class RazorpaySignatureVerifier {

    private static final String HMAC_SHA256 = "HmacSHA256";

    public boolean isValidCheckoutSignature(
            String razorpayOrderId,
            String razorpayPaymentId,
            String providedSignature,
            String keySecret
    ) {
        if (isBlank(razorpayOrderId) || isBlank(razorpayPaymentId)
                || isBlank(providedSignature) || isBlank(keySecret)) {
            return false;
        }

        String payload = razorpayOrderId.trim() + "|" + razorpayPaymentId.trim();
        return verifyHmacHex(payload, providedSignature.trim(), keySecret.trim());
    }

    public boolean isValidWebhookSignature(
            byte[] rawPayload,
            String providedSignature,
            String webhookSecret
    ) {
        if (rawPayload == null || rawPayload.length == 0
                || isBlank(providedSignature) || isBlank(webhookSecret)) {
            return false;
        }
        return verifyHmacHex(rawPayload, providedSignature.trim(), webhookSecret.trim());
    }

    public boolean verifyHmacHex(String payload, String providedHexSignature, String secret) {
        if (payload == null) {
            return false;
        }
        return verifyHmacHex(payload.getBytes(StandardCharsets.UTF_8), providedHexSignature, secret);
    }

    public boolean verifyHmacHex(byte[] payloadBytes, String providedHexSignature, String secret) {
        if (payloadBytes == null || isBlank(providedHexSignature) || isBlank(secret)) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));
            byte[] expectedBytes = mac.doFinal(payloadBytes);
            String expectedHex = HexFormat.of().formatHex(expectedBytes);
            String normalizedProvided = providedHexSignature.toLowerCase(Locale.ROOT);
            return MessageDigest.isEqual(
                    expectedHex.getBytes(StandardCharsets.UTF_8),
                    normalizedProvided.getBytes(StandardCharsets.UTF_8)
            );
        } catch (GeneralSecurityException ex) {
            return false;
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
