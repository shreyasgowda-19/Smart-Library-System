package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.ReconciliationStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Admin request to update or resolve a payment reconciliation investigation without altering borrowing paid state.
 */
public record ResolveReconciliationRequest(
        @NotNull(message = "Reconciliation status is required")
        ReconciliationStatus status,

        @Size(max = 500, message = "Resolution notes must not exceed 500 characters")
        String resolutionNotes,

        @Size(max = 120, message = "Manual reference ID must not exceed 120 characters")
        String manualReferenceId
) {
}
