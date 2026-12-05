package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.PaymentReconciliationResponse;
import com.smartlibrary.backend.dto.ResolveReconciliationRequest;
import com.smartlibrary.backend.entity.Book;
import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.entity.FinePaymentStatus;
import com.smartlibrary.backend.entity.PaymentReconciliation;
import com.smartlibrary.backend.entity.ReconciliationReasonCode;
import com.smartlibrary.backend.entity.ReconciliationStatus;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.exception.InvalidPaymentVerificationException;
import com.smartlibrary.backend.repository.PaymentReconciliationRepository;
import com.smartlibrary.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentReconciliationServiceTest {

    @Mock
    private PaymentReconciliationRepository paymentReconciliationRepository;

    @Mock
    private UserRepository userRepository;

    private PaymentReconciliationService service;
    private User admin;
    private User librarian;
    private Borrowing borrowing;
    private PaymentReconciliation reconciliation;

    @BeforeEach
    void setUp() {
        service = new PaymentReconciliationService(paymentReconciliationRepository, userRepository);

        admin = new User();
        admin.setId(1L);
        admin.setFullName("System Admin");
        admin.setEmail("admin@library.org");
        admin.setRole(UserRole.ADMIN);

        librarian = new User();
        librarian.setId(2L);
        librarian.setFullName("Librarian");
        librarian.setEmail("librarian@library.org");
        librarian.setRole(UserRole.LIBRARIAN);

        User student = new User();
        student.setId(3L);
        student.setFullName("Rahul Sharma");
        student.setEmail("student@library.org");
        student.setRole(UserRole.STUDENT);

        Book book = new Book();
        book.setId(10L);
        book.setTitle("Clean Code");

        borrowing = new Borrowing();
        borrowing.setId(100L);
        borrowing.setBook(book);
        borrowing.setStudent(student);
        borrowing.setStatus(BorrowingStatus.RETURNED);
        borrowing.setFineAmount(new BigDecimal("15.00"));
        borrowing.setFinePaymentStatus(FinePaymentStatus.PAID);

        reconciliation = new PaymentReconciliation();
        reconciliation.setId(55L);
        reconciliation.setBorrowing(borrowing);
        reconciliation.setRazorpayOrderId("order_100");
        reconciliation.setRazorpayPaymentId("pay_dup_200");
        reconciliation.setAmountPaise(1500L);
        reconciliation.setCurrency("INR");
        reconciliation.setReasonCode(ReconciliationReasonCode.OFFLINE_CASH_CONFLICT);
        reconciliation.setDescription("Cash conflict");
        reconciliation.setStatus(ReconciliationStatus.OPEN);
    }

    @Test
    void adminResolveManuallyReportedRefundSetsAuditFieldsAndLeavesBorrowingUntouched() {
        when(userRepository.findByEmailIgnoreCase("admin@library.org")).thenReturn(Optional.of(admin));
        when(paymentReconciliationRepository.findByIdForUpdate(55L)).thenReturn(Optional.of(reconciliation));
        when(paymentReconciliationRepository.save(any(PaymentReconciliation.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        ResolveReconciliationRequest request = new ResolveReconciliationRequest(
                ReconciliationStatus.MANUALLY_REPORTED_REFUND,
                "Processed manual refund via Razorpay dashboard",
                "rfnd_manual_999"
        );

        PaymentReconciliationResponse response = service.resolveReconciliation(55L, request, "admin@library.org");

        assertThat(response.status()).isEqualTo(ReconciliationStatus.MANUALLY_REPORTED_REFUND);
        assertThat(response.resolvedByEmail()).isEqualTo("admin@library.org");
        assertThat(response.resolvedAt()).isNotNull();
        assertThat(response.resolutionNotes()).contains("rfnd_manual_999");
        assertThat(borrowing.getFinePaymentStatus()).isEqualTo(FinePaymentStatus.PAID);
    }

    @Test
    void terminalResolutionRequiresNonBlankNotes() {
        when(userRepository.findByEmailIgnoreCase("admin@library.org")).thenReturn(Optional.of(admin));
        when(paymentReconciliationRepository.findByIdForUpdate(55L)).thenReturn(Optional.of(reconciliation));

        ResolveReconciliationRequest request = new ResolveReconciliationRequest(
                ReconciliationStatus.RESOLVED_NO_ACTION,
                "   ",
                null
        );

        assertThatThrownBy(() -> service.resolveReconciliation(55L, request, "admin@library.org"))
                .isInstanceOf(InvalidPaymentVerificationException.class);
    }

    @Test
    void nonAdminCannotResolveReconciliation() {
        when(userRepository.findByEmailIgnoreCase("librarian@library.org")).thenReturn(Optional.of(librarian));

        ResolveReconciliationRequest request = new ResolveReconciliationRequest(
                ReconciliationStatus.UNDER_REVIEW,
                "Investigating",
                null
        );

        assertThatThrownBy(() -> service.resolveReconciliation(55L, request, "librarian@library.org"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void listReconciliationsSupportsOptionalStatusFiltering() {
        when(paymentReconciliationRepository.findByStatusInOrderByIdDesc(List.of(ReconciliationStatus.OPEN)))
                .thenReturn(List.of(reconciliation));

        List<PaymentReconciliationResponse> results = service.listReconciliations(List.of(ReconciliationStatus.OPEN));

        assertThat(results).hasSize(1);
        assertThat(results.get(0).reasonCode()).isEqualTo(ReconciliationReasonCode.OFFLINE_CASH_CONFLICT);
    }
}
