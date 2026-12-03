package com.smartlibrary.backend.service;

import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.FinePaymentStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Shared fine calculation logic using {@link BigDecimal} arithmetic.
 */
public final class FineCalculator {

    public static final BigDecimal DEFAULT_DAILY_RATE = new BigDecimal("5.00");

    private FineCalculator() {
    }

    public static long calculateOverdueDays(LocalDate dueDate, LocalDate effectiveEndDate) {
        if (dueDate == null || effectiveEndDate == null || !effectiveEndDate.isAfter(dueDate)) {
            return 0L;
        }
        return ChronoUnit.DAYS.between(dueDate, effectiveEndDate);
    }

    public static BigDecimal normalizeDailyRate(BigDecimal dailyRate) {
        if (dailyRate == null || dailyRate.compareTo(BigDecimal.ZERO) < 0) {
            return DEFAULT_DAILY_RATE;
        }
        return dailyRate.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Computes and updates fine fields on a borrowing record without duplicating finalized or paid fines.
     * Once a return request date or return date is recorded, the fine is frozen at that date.
     *
     * @return true if the borrowing entity state changed and should be persisted
     */
    public static boolean applyFineIfNeeded(Borrowing borrowing, LocalDate today, BigDecimal dailyRate) {
        boolean hasFrozenReturnDate = borrowing.getReturnDate() != null
                || borrowing.getReturnRequestDate() != null;

        if (hasFrozenReturnDate && borrowing.getFineCalculatedAt() != null) {
            return false;
        }
        if (borrowing.getFinePaymentStatus() == FinePaymentStatus.PAID) {
            return false;
        }

        LocalDate effectiveEnd = borrowing.getReturnDate() != null
                ? borrowing.getReturnDate()
                : (borrowing.getReturnRequestDate() != null ? borrowing.getReturnRequestDate() : today);
        long overdueDays = calculateOverdueDays(borrowing.getDueDate(), effectiveEnd);
        BigDecimal rate = normalizeDailyRate(dailyRate);
        BigDecimal zero = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        if (overdueDays > 0) {
            BigDecimal computedFine = rate.multiply(BigDecimal.valueOf(overdueDays))
                    .setScale(2, RoundingMode.HALF_UP);
            boolean changed = borrowing.getFineAmount() == null
                    || borrowing.getFineAmount().compareTo(computedFine) != 0
                    || borrowing.getFinePaymentStatus() != FinePaymentStatus.UNPAID;

            borrowing.setFineAmount(computedFine);
            borrowing.setFinePaymentStatus(FinePaymentStatus.UNPAID);
            if (hasFrozenReturnDate) {
                borrowing.setFineCalculatedAt(Instant.now());
                changed = true;
            }
            return changed;
        }

        if (hasFrozenReturnDate && borrowing.getFineCalculatedAt() == null) {
            borrowing.setFineAmount(zero);
            borrowing.setFinePaymentStatus(FinePaymentStatus.NONE);
            borrowing.setFineCalculatedAt(Instant.now());
            return true;
        }

        return false;
    }
}
