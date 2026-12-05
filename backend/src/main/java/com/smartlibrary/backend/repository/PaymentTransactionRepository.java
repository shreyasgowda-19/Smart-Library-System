package com.smartlibrary.backend.repository;

import com.smartlibrary.backend.entity.PaymentTransaction;
import com.smartlibrary.backend.entity.PaymentTransactionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link PaymentTransaction} entities.
 */
public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT pt FROM PaymentTransaction pt WHERE pt.razorpayOrderId = :razorpayOrderId")
    Optional<PaymentTransaction> findByRazorpayOrderIdForUpdate(@Param("razorpayOrderId") String razorpayOrderId);

    @Query("SELECT pt.borrowing.id FROM PaymentTransaction pt WHERE pt.razorpayOrderId = :razorpayOrderId")
    Optional<Long> findBorrowingIdByRazorpayOrderId(@Param("razorpayOrderId") String razorpayOrderId);

    Optional<PaymentTransaction> findByRazorpayOrderId(String razorpayOrderId);

    Optional<PaymentTransaction> findByRazorpayPaymentId(String razorpayPaymentId);

    boolean existsByBorrowingIdAndStatus(Long borrowingId, PaymentTransactionStatus status);

    Optional<PaymentTransaction> findFirstByBorrowingIdAndStatusOrderByIdDesc(
            Long borrowingId,
            PaymentTransactionStatus status
    );

    List<PaymentTransaction> findAllByBorrowingIdAndStatus(Long borrowingId, PaymentTransactionStatus status);

    @EntityGraph(attributePaths = {"borrowing", "borrowing.book", "student", "verifiedBy"})
    List<PaymentTransaction> findByBorrowingIdOrderByIdDesc(Long borrowingId);

    @EntityGraph(attributePaths = {"borrowing", "borrowing.book", "student", "verifiedBy"})
    List<PaymentTransaction> findByStudentIdOrderByIdDesc(Long studentId);
}
