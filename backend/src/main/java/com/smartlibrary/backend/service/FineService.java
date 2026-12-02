package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.FineResponse;
import com.smartlibrary.backend.dto.FineSummaryResponse;
import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.FinePaymentStatus;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.exception.InvalidBorrowingOperationException;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.repository.BorrowingRepository;
import com.smartlibrary.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Business service handling overdue fine calculations, queries, summaries, and fine settlement.
 */
@Service
public class FineService {

    private final BorrowingRepository borrowingRepository;
    private final UserRepository userRepository;
    private final BigDecimal dailyFineRate;

    public FineService(
            BorrowingRepository borrowingRepository,
            UserRepository userRepository,
            @Value("${app.fines.daily-rate:5.00}") BigDecimal dailyFineRate
    ) {
        this.borrowingRepository = borrowingRepository;
        this.userRepository = userRepository;
        this.dailyFineRate = FineCalculator.normalizeDailyRate(dailyFineRate);
    }

    @Transactional
    public List<FineResponse> getAllFines() {
        LocalDate today = LocalDate.now();
        List<Borrowing> borrowings = borrowingRepository.findAllWithDetails();
        return syncAndFilterFines(borrowings, today);
    }

    @Transactional
    public List<FineResponse> getStudentFines(Long studentId, String requesterEmail, boolean isStaff) {
        if (!isStaff) {
            User requester = findUserByEmailOrThrow(requesterEmail);
            if (!requester.getId().equals(studentId)) {
                throw new AccessDeniedException("Students can only view their own fine records");
            }
        } else {
            User student = userRepository.findById(studentId)
                    .orElseThrow(() -> new ResourceNotFoundException("Student not found with id: " + studentId));
            if (student.getRole() != UserRole.STUDENT) {
                throw new InvalidBorrowingOperationException("User with id " + studentId + " is not a STUDENT");
            }
        }

        LocalDate today = LocalDate.now();
        List<Borrowing> borrowings = borrowingRepository.findByStudentIdWithDetails(studentId);
        return syncAndFilterFines(borrowings, today);
    }

    @Transactional
    public FineSummaryResponse getFineSummary() {
        List<FineResponse> fines = getAllFines();
        long unpaidCount = 0L;
        long paidCount = 0L;
        BigDecimal totalAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalUnpaid = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalPaid = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        for (FineResponse fine : fines) {
            BigDecimal amount = fine.fineAmount() != null ? fine.fineAmount() : BigDecimal.ZERO;
            totalAmount = totalAmount.add(amount);
            if (fine.paymentStatus() == FinePaymentStatus.UNPAID) {
                unpaidCount++;
                totalUnpaid = totalUnpaid.add(amount);
            } else if (fine.paymentStatus() == FinePaymentStatus.PAID) {
                paidCount++;
                totalPaid = totalPaid.add(amount);
            }
        }

        return new FineSummaryResponse(
                dailyFineRate,
                fines.size(),
                unpaidCount,
                paidCount,
                totalAmount.setScale(2, RoundingMode.HALF_UP),
                totalUnpaid.setScale(2, RoundingMode.HALF_UP),
                totalPaid.setScale(2, RoundingMode.HALF_UP)
        );
    }

    @Transactional
    public FineResponse markFineAsPaid(Long borrowingId) {
        Borrowing borrowing = borrowingRepository.findByIdForUpdate(borrowingId)
                .orElseThrow(() -> new ResourceNotFoundException("Borrowing record not found with id: " + borrowingId));

        if (borrowing.getReturnDate() == null) {
            throw new InvalidBorrowingOperationException("Book must be returned before marking fine as paid");
        }

        LocalDate today = LocalDate.now();
        FineCalculator.applyFineIfNeeded(borrowing, today, dailyFineRate);

        if (borrowing.getFinePaymentStatus() == FinePaymentStatus.PAID) {
            throw new InvalidBorrowingOperationException("Fine for borrowing record " + borrowingId + " is already paid");
        }
        if (borrowing.getFineAmount() == null || borrowing.getFineAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidBorrowingOperationException("No fine exists for borrowing record " + borrowingId);
        }

        borrowing.setFinePaymentStatus(FinePaymentStatus.PAID);
        Borrowing saved = borrowingRepository.save(borrowing);
        return FineResponse.from(saved, today);
    }

    private List<FineResponse> syncAndFilterFines(List<Borrowing> borrowings, LocalDate today) {
        List<Borrowing> updated = new ArrayList<>();
        for (Borrowing borrowing : borrowings) {
            if (FineCalculator.applyFineIfNeeded(borrowing, today, dailyFineRate)) {
                updated.add(borrowing);
            }
        }
        if (!updated.isEmpty()) {
            borrowingRepository.saveAll(updated);
        }

        return borrowings.stream()
                .filter(this::hasFineRecord)
                .map(borrowing -> FineResponse.from(borrowing, today))
                .toList();
    }

    private boolean hasFineRecord(Borrowing borrowing) {
        return borrowing.getFinePaymentStatus() == FinePaymentStatus.UNPAID
                || borrowing.getFinePaymentStatus() == FinePaymentStatus.PAID
                || (borrowing.getFineAmount() != null && borrowing.getFineAmount().compareTo(BigDecimal.ZERO) > 0);
    }

    private User findUserByEmailOrThrow(String email) {
        if (email == null || email.trim().isEmpty()) {
            throw new AccessDeniedException("Authenticated user email is required");
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        return userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with email: " + normalizedEmail));
    }
}
