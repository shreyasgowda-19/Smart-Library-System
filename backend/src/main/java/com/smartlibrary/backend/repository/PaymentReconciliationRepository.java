package com.smartlibrary.backend.repository;

import com.smartlibrary.backend.entity.PaymentReconciliation;
import com.smartlibrary.backend.entity.ReconciliationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link PaymentReconciliation} admin investigation records.
 */
public interface PaymentReconciliationRepository extends JpaRepository<PaymentReconciliation, Long> {

    Optional<PaymentReconciliation> findByRazorpayPaymentId(String razorpayPaymentId);

    boolean existsByRazorpayPaymentId(String razorpayPaymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT pr FROM PaymentReconciliation pr WHERE pr.id = :id")
    Optional<PaymentReconciliation> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = {
            "webhookEvent",
            "paymentAttempt",
            "borrowing",
            "borrowing.book",
            "borrowing.student",
            "paymentTransaction",
            "resolvedBy"
    })
    List<PaymentReconciliation> findAllByOrderByIdDesc();

    @EntityGraph(attributePaths = {
            "webhookEvent",
            "paymentAttempt",
            "borrowing",
            "borrowing.book",
            "borrowing.student",
            "paymentTransaction",
            "resolvedBy"
    })
    List<PaymentReconciliation> findByStatusInOrderByIdDesc(Collection<ReconciliationStatus> statuses);
}
