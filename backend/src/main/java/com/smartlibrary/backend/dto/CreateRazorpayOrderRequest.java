package com.smartlibrary.backend.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Request payload to initiate a Razorpay online fine payment order for a borrowing.
 * Payable amount is always computed strictly on the backend.
 */
public record CreateRazorpayOrderRequest(
        @NotNull(message = "Borrowing ID is required")
        Long borrowingId
) {
}
