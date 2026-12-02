package com.smartlibrary.backend.dto;

import java.math.BigDecimal;

/**
 * Aggregated fine summary payload for administrators.
 */
public record FineSummaryResponse(
        BigDecimal dailyFineRate,
        long totalFineRecords,
        long unpaidCount,
        long paidCount,
        BigDecimal totalFineAmount,
        BigDecimal totalUnpaidAmount,
        BigDecimal totalPaidAmount
) {
}
