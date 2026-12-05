package com.smartlibrary.backend.repository;

import com.smartlibrary.backend.entity.PaymentAttempt;
import com.smartlibrary.backend.entity.PaymentAttemptStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link PaymentAttempt} records.
 */
public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, Long> {

    Optional<PaymentAttempt> findByRazorpayPaymentId(String razorpayPaymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT pa FROM PaymentAttempt pa WHERE pa.razorpayPaymentId = :razorpayPaymentId")
    Optional<PaymentAttempt> findByRazorpayPaymentIdForUpdate(@Param("razorpayPaymentId") String razorpayPaymentId);

    List<PaymentAttempt> findByPaymentTransactionIdOrderByIdDesc(Long paymentTransactionId);

    List<PaymentAttempt> findByBorrowingIdOrderByIdDesc(Long borrowingId);

    List<PaymentAttempt> findByRazorpayOrderIdOrderByIdDesc(String razorpayOrderId);

    boolean existsByRazorpayOrderIdAndAttemptStatus(String razorpayOrderId, PaymentAttemptStatus attemptStatus);
}
