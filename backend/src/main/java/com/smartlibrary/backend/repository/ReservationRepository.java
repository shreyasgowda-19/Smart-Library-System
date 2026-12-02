package com.smartlibrary.backend.repository;

import com.smartlibrary.backend.entity.Reservation;
import com.smartlibrary.backend.entity.ReservationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link Reservation} entities.
 */
public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reservation r WHERE r.id = :id")
    Optional<Reservation> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = {"book", "student"})
    @Query("SELECT r FROM Reservation r WHERE r.id = :id")
    Optional<Reservation> findWithDetailsById(@Param("id") Long id);

    @EntityGraph(attributePaths = {"book", "student"})
    @Query("SELECT r FROM Reservation r ORDER BY r.id DESC")
    List<Reservation> findAllWithDetails();

    @EntityGraph(attributePaths = {"book", "student"})
    @Query("SELECT r FROM Reservation r WHERE r.student.id = :studentId ORDER BY r.id DESC")
    List<Reservation> findByStudentIdWithDetails(@Param("studentId") Long studentId);

    @EntityGraph(attributePaths = {"book", "student"})
    @Query("SELECT r FROM Reservation r WHERE r.status = :status ORDER BY r.reservationDate ASC, r.id ASC")
    List<Reservation> findByStatusWithDetails(@Param("status") ReservationStatus status);

    Optional<Reservation> findByStudentIdAndBookIdAndStatus(
            Long studentId,
            Long bookId,
            ReservationStatus status
    );
}
