package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.FineResponse;
import com.smartlibrary.backend.dto.FineSummaryResponse;
import com.smartlibrary.backend.entity.Book;
import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.entity.FinePaymentStatus;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.exception.InvalidBorrowingOperationException;
import com.smartlibrary.backend.repository.BorrowingRepository;
import com.smartlibrary.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FineServiceTest {

    @Mock
    private BorrowingRepository borrowingRepository;

    @Mock
    private UserRepository userRepository;

    private FineService fineService;

    @BeforeEach
    void setUp() {
        fineService = new FineService(borrowingRepository, userRepository, new BigDecimal("5.00"));
    }

    @Test
    void zeroFineWhenReturnedOnOrBeforeDueDate() {
        Borrowing onTime = buildBorrowing(
                1L, LocalDate.now().minusDays(10), LocalDate.now().plusDays(4),
                LocalDate.now(), BorrowingStatus.RETURNED, BigDecimal.ZERO, FinePaymentStatus.NONE, null
        );
        when(borrowingRepository.findAllWithDetails()).thenReturn(List.of(onTime));

        List<FineResponse> fines = fineService.getAllFines();

        assertEquals(0, fines.size());
        assertEquals(new BigDecimal("0.00"), onTime.getFineAmount());
        assertEquals(FinePaymentStatus.NONE, onTime.getFinePaymentStatus());
        assertNotNull(onTime.getFineCalculatedAt());
    }

    @Test
    void overdueFineCalculatedForReturnedLateBook() {
        Borrowing returnedLate = buildBorrowing(
                2L, LocalDate.now().minusDays(20), LocalDate.now().minusDays(6),
                LocalDate.now().minusDays(2), BorrowingStatus.RETURNED,
                new BigDecimal("0.00"), FinePaymentStatus.NONE, null
        );
        when(borrowingRepository.findAllWithDetails()).thenReturn(List.of(returnedLate));

        List<FineResponse> fines = fineService.getAllFines();

        assertEquals(1, fines.size());
        assertEquals(4L, fines.get(0).overdueDays());
        assertEquals(new BigDecimal("20.00"), fines.get(0).fineAmount());
        assertEquals(FinePaymentStatus.UNPAID, fines.get(0).paymentStatus());
        assertNotNull(fines.get(0).fineCalculatedAt());
    }

    @Test
    void overdueFineCalculatedForUnreturnedBookUsingTodaysDate() {
        Borrowing stillOutOverdue = buildBorrowing(
                3L, LocalDate.now().minusDays(17), LocalDate.now().minusDays(3),
                null, BorrowingStatus.ISSUED,
                new BigDecimal("0.00"), FinePaymentStatus.NONE, null
        );
        when(borrowingRepository.findAllWithDetails()).thenReturn(List.of(stillOutOverdue));

        List<FineResponse> fines = fineService.getAllFines();

        assertEquals(1, fines.size());
        assertEquals(3L, fines.get(0).overdueDays());
        assertEquals(new BigDecimal("15.00"), fines.get(0).fineAmount());
        assertEquals(FinePaymentStatus.UNPAID, fines.get(0).paymentStatus());
    }

    @Test
    void preventsDuplicateRecalculationForFinalizedFine() {
        Instant originalCalculatedAt = Instant.now().minusSeconds(3600);
        Borrowing finalized = buildBorrowing(
                4L, LocalDate.now().minusDays(20), LocalDate.now().minusDays(6),
                LocalDate.now().minusDays(2), BorrowingStatus.RETURNED,
                new BigDecimal("20.00"), FinePaymentStatus.UNPAID, originalCalculatedAt
        );
        when(borrowingRepository.findAllWithDetails()).thenReturn(List.of(finalized));

        List<FineResponse> fines = fineService.getAllFines();

        assertEquals(1, fines.size());
        assertEquals(new BigDecimal("20.00"), fines.get(0).fineAmount());
        assertEquals(originalCalculatedAt, finalized.getFineCalculatedAt());
        verify(borrowingRepository, never()).saveAll(any());
    }

    @Test
    void markFineAsPaidUpdatesStatusAndSummaryAggregatesBigDecimalAmounts() {
        Borrowing unpaid = buildBorrowing(
                5L, LocalDate.now().minusDays(20), LocalDate.now().minusDays(6),
                LocalDate.now().minusDays(2), BorrowingStatus.RETURNED,
                new BigDecimal("20.00"), FinePaymentStatus.UNPAID, Instant.now()
        );
        Borrowing paid = buildBorrowing(
                6L, LocalDate.now().minusDays(25), LocalDate.now().minusDays(11),
                LocalDate.now().minusDays(9), BorrowingStatus.RETURNED,
                new BigDecimal("10.00"), FinePaymentStatus.PAID, Instant.now()
        );

        when(borrowingRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(unpaid));
        when(borrowingRepository.save(any(Borrowing.class))).thenAnswer(invocation -> invocation.getArgument(0));

        FineResponse paidResponse = fineService.markFineAsPaid(5L);
        assertEquals(FinePaymentStatus.PAID, paidResponse.paymentStatus());

        when(borrowingRepository.findAllWithDetails()).thenReturn(List.of(unpaid, paid));
        FineSummaryResponse summary = fineService.getFineSummary();

        assertEquals(new BigDecimal("5.00"), summary.dailyFineRate());
        assertEquals(2L, summary.totalFineRecords());
        assertEquals(0L, summary.unpaidCount());
        assertEquals(2L, summary.paidCount());
        assertEquals(new BigDecimal("30.00"), summary.totalFineAmount());
        assertEquals(new BigDecimal("0.00"), summary.totalUnpaidAmount());
        assertEquals(new BigDecimal("30.00"), summary.totalPaidAmount());
    }

    @Test
    void markFineAsPaidAllowedForPendingReturnRequestAndFreezesAtRequestDate() {
        LocalDate requestDate = LocalDate.now().minusDays(3);
        Borrowing returnRequested = buildBorrowing(
                7L, LocalDate.now().minusDays(20), LocalDate.now().minusDays(6),
                null, BorrowingStatus.RETURN_REQUESTED,
                new BigDecimal("15.00"), FinePaymentStatus.UNPAID, null
        );
        returnRequested.setReturnRequestDate(requestDate);

        when(borrowingRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(returnRequested));
        when(borrowingRepository.save(any(Borrowing.class))).thenAnswer(invocation -> invocation.getArgument(0));

        FineResponse paid = fineService.markFineAsPaid(7L);

        assertEquals(FinePaymentStatus.PAID, paid.paymentStatus());
        assertEquals(3L, paid.overdueDays());
        assertEquals(new BigDecimal("15.00"), paid.fineAmount());
        assertEquals(requestDate, paid.returnRequestDate());
    }

    @Test
    void markFineAsPaidAllowedForOverdueWalkInBorrowing() {
        Borrowing walkInOverdue = buildBorrowing(
                8L, LocalDate.now().minusDays(18), LocalDate.now().minusDays(4),
                null, BorrowingStatus.ISSUED,
                new BigDecimal("20.00"), FinePaymentStatus.UNPAID, null
        );
        when(borrowingRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(walkInOverdue));
        when(borrowingRepository.save(any(Borrowing.class))).thenAnswer(invocation -> invocation.getArgument(0));

        FineResponse paid = fineService.markFineAsPaid(8L);

        assertEquals(FinePaymentStatus.PAID, paid.paymentStatus());
        assertEquals(new BigDecimal("20.00"), paid.fineAmount());
    }

    @Test
    void markFineAsPaidRejectsWhenNoFineExists() {
        Borrowing onTimeActive = buildBorrowing(
                9L, LocalDate.now().minusDays(2), LocalDate.now().plusDays(12),
                null, BorrowingStatus.ISSUED,
                BigDecimal.ZERO, FinePaymentStatus.NONE, null
        );
        when(borrowingRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(onTimeActive));

        assertThrows(InvalidBorrowingOperationException.class, () -> fineService.markFineAsPaid(9L));
    }

    @Test
    void getAllFinesFreezesAmountAtReturnRequestDate() {
        LocalDate requestDate = LocalDate.now().minusDays(4);
        Borrowing requested = buildBorrowing(
                10L, LocalDate.now().minusDays(21), LocalDate.now().minusDays(7),
                null, BorrowingStatus.RETURN_REQUESTED,
                BigDecimal.ZERO, FinePaymentStatus.NONE, null
        );
        requested.setReturnRequestDate(requestDate);

        when(borrowingRepository.findAllWithDetails()).thenReturn(List.of(requested));

        List<FineResponse> fines = fineService.getAllFines();

        assertEquals(1, fines.size());
        assertEquals(3L, fines.get(0).overdueDays());
        assertEquals(new BigDecimal("15.00"), fines.get(0).fineAmount());
        assertNotNull(fines.get(0).fineCalculatedAt());
    }

    @Test
    void studentCannotViewAnotherStudentsFines() {
        User student = new User("Rahul", "rahul@student.com", "$2a$10$hash", UserRole.STUDENT);
        student.setId(2L);
        when(userRepository.findByEmailIgnoreCase("rahul@student.com")).thenReturn(Optional.of(student));

        assertThrows(AccessDeniedException.class,
                () -> fineService.getStudentFines(3L, "rahul@student.com", false));
    }

    private Borrowing buildBorrowing(
            Long id,
            LocalDate issueDate,
            LocalDate dueDate,
            LocalDate returnDate,
            BorrowingStatus status,
            BigDecimal fineAmount,
            FinePaymentStatus paymentStatus,
            Instant fineCalculatedAt
    ) {
        Book book = new Book("Clean Code", "Robert C. Martin", "978-0132350884", "Prentice Hall", "Software", 5, 4);
        book.setId(30L);
        User student = new User("Rahul Sharma", "rahul@student.com", "$2a$10$hash", UserRole.STUDENT);
        student.setId(2L);
        User librarian = new User("Lib User", "lib@library.org", "$2a$10$hash", UserRole.LIBRARIAN);
        librarian.setId(10L);

        Borrowing borrowing = new Borrowing(book, student, librarian, issueDate, dueDate, status);
        borrowing.setId(id);
        borrowing.setReturnDate(returnDate);
        borrowing.setFineAmount(fineAmount);
        borrowing.setFinePaymentStatus(paymentStatus);
        borrowing.setFineCalculatedAt(fineCalculatedAt);
        return borrowing;
    }
}
