package com.smartlibrary.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Client callback payload submitted after Razorpay Checkout completion for server-side verification.
 */
public record VerifyRazorpayPaymentRequest(
        @NotNull(message = "Borrowing ID is required")
        Long borrowingId,

        @NotBlank(message = "Razorpay order ID is required")
        String razorpayOrderId,

        @NotBlank(message = "Razorpay payment ID is required")
        String razorpayPaymentId,

        @NotBlank(message = "Razorpay signature is required")
        String razorpaySignature
) {
}
