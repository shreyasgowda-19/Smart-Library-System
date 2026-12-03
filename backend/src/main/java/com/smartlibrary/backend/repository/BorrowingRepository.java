package com.smartlibrary.backend.repository;

import com.smartlibrary.backend.entity.Borrowing;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link Borrowing} entities.
 */
public interface BorrowingRepository extends JpaRepository<Borrowing, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT br FROM Borrowing br WHERE br.id = :id")
    Optional<Borrowing> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = {"book", "student", "issuedBy", "returnApprovedBy"})
    @Query("SELECT br FROM Borrowing br WHERE br.id = :id")
    Optional<Borrowing> findWithDetailsById(@Param("id") Long id);

    @EntityGraph(attributePaths = {"book", "student", "issuedBy", "returnApprovedBy"})
    @Query("SELECT br FROM Borrowing br ORDER BY br.id DESC")
    List<Borrowing> findAllWithDetails();

    @EntityGraph(attributePaths = {"book", "student", "issuedBy", "returnApprovedBy"})
    @Query("SELECT br FROM Borrowing br WHERE br.student.id = :studentId ORDER BY br.id DESC")
    List<Borrowing> findByStudentIdWithDetails(@Param("studentId") Long studentId);

    @EntityGraph(attributePaths = {"book", "student", "issuedBy", "returnApprovedBy"})
    @Query("""
            SELECT br FROM Borrowing br
            WHERE br.status = com.smartlibrary.backend.entity.BorrowingStatus.RETURN_REQUESTED
            ORDER BY br.returnRequestDate ASC, br.id ASC
            """)
    List<Borrowing> findReturnRequestedBorrowings();

    @EntityGraph(attributePaths = {"book", "student", "issuedBy", "returnApprovedBy"})
    @Query("""
            SELECT br FROM Borrowing br
            WHERE br.returnDate IS NULL
              AND (br.status = com.smartlibrary.backend.entity.BorrowingStatus.OVERDUE
                   OR (br.status = com.smartlibrary.backend.entity.BorrowingStatus.ISSUED AND br.dueDate < :today))
            ORDER BY br.dueDate ASC, br.id ASC
            """)
    List<Borrowing> findOverdueBorrowings(@Param("today") LocalDate today);

    @EntityGraph(attributePaths = {"book", "student", "issuedBy", "returnApprovedBy"})
    @Query("""
            SELECT br FROM Borrowing br
            WHERE br.returnDate IS NULL
              AND br.status = com.smartlibrary.backend.entity.BorrowingStatus.ISSUED
              AND br.dueDate > :today
              AND br.dueDate <= :reminderEndDate
            ORDER BY br.dueDate ASC, br.id ASC
            """)
    List<Borrowing> findDueSoonBorrowings(
            @Param("today") LocalDate today,
            @Param("reminderEndDate") LocalDate reminderEndDate
    );

    @EntityGraph(attributePaths = {"book", "student", "issuedBy", "returnApprovedBy"})
    @Query("""
            SELECT br FROM Borrowing br
            WHERE br.returnDate IS NULL
              AND br.status = com.smartlibrary.backend.entity.BorrowingStatus.ISSUED
              AND br.dueDate = :today
            ORDER BY br.id ASC
            """)
    List<Borrowing> findDueTodayBorrowings(@Param("today") LocalDate today);
}
