package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.BorrowingResponse;
import com.smartlibrary.backend.dto.CreateReservationRequest;
import com.smartlibrary.backend.dto.FulfillReservationResponse;
import com.smartlibrary.backend.dto.IssueBookRequest;
import com.smartlibrary.backend.dto.ReservationResponse;
import com.smartlibrary.backend.entity.Book;
import com.smartlibrary.backend.entity.Reservation;
import com.smartlibrary.backend.entity.ReservationStatus;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.exception.DuplicateReservationException;
import com.smartlibrary.backend.exception.InvalidReservationOperationException;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.repository.BookRepository;
import com.smartlibrary.backend.repository.ReservationRepository;
import com.smartlibrary.backend.repository.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Business service handling student book reservations, cancellation, expiry detection, and fulfillment.
 */
@Service
public class ReservationService {

    public static final int DEFAULT_RESERVATION_DAYS = 7;

    private final ReservationRepository reservationRepository;
    private final BookRepository bookRepository;
    private final UserRepository userRepository;
    private final BorrowingService borrowingService;

    public ReservationService(
            ReservationRepository reservationRepository,
            BookRepository bookRepository,
            UserRepository userRepository,
            BorrowingService borrowingService
    ) {
        this.reservationRepository = reservationRepository;
        this.bookRepository = bookRepository;
        this.userRepository = userRepository;
        this.borrowingService = borrowingService;
    }

    @Transactional
    public ReservationResponse createReservation(CreateReservationRequest request, String studentEmail) {
        User student = findUserByEmailOrThrow(studentEmail);
        if (student.getRole() != UserRole.STUDENT) {
            throw new AccessDeniedException("Only STUDENT accounts can create reservations");
        }

        Book book = bookRepository.findById(request.bookId())
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + request.bookId()));

        LocalDate today = LocalDate.now();
        reservationRepository.findByStudentIdAndBookIdAndStatus(student.getId(), book.getId(), ReservationStatus.PENDING)
                .ifPresent(existing -> {
                    if (isExpiredPending(existing, today)) {
                        existing.setStatus(ReservationStatus.EXPIRED);
                        reservationRepository.saveAndFlush(existing);
                    } else {
                        throw new DuplicateReservationException(
                                "Student already has an active pending reservation for book: " + book.getTitle()
                        );
                    }
                });

        LocalDate expiryDate = (request.expiryDate() != null)
                ? request.expiryDate()
                : today.plusDays(DEFAULT_RESERVATION_DAYS);
        if (expiryDate.isBefore(today)) {
            throw new InvalidReservationOperationException("Expiry date cannot be before reservation date");
        }

        Reservation reservation = new Reservation(
                book,
                student,
                today,
                expiryDate,
                ReservationStatus.PENDING
        );
        return ReservationResponse.from(reservationRepository.save(reservation));
    }

    @Transactional
    public List<ReservationResponse> getAllReservations() {
        List<Reservation> reservations = reservationRepository.findAllWithDetails();
        expireOverdueReservations(reservations, LocalDate.now());
        return reservations.stream()
                .map(ReservationResponse::from)
                .toList();
    }

    @Transactional
    public List<ReservationResponse> getPendingReservations() {
        LocalDate today = LocalDate.now();
        List<Reservation> pending = reservationRepository.findByStatusWithDetails(ReservationStatus.PENDING);
        expireOverdueReservations(pending, today);
        return pending.stream()
                .filter(reservation -> reservation.getStatus() == ReservationStatus.PENDING)
                .map(ReservationResponse::from)
                .toList();
    }

    @Transactional
    public ReservationResponse getReservationById(Long id, String requesterEmail, boolean isStaff) {
        Reservation reservation = reservationRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation not found with id: " + id));

        verifyOwnershipOrStaff(reservation, requesterEmail, isStaff,
                "Students can only view their own reservations");

        LocalDate today = LocalDate.now();
        if (isExpiredPending(reservation, today)) {
            reservation.setStatus(ReservationStatus.EXPIRED);
            reservationRepository.save(reservation);
        }
        return ReservationResponse.from(reservation);
    }

    @Transactional
    public List<ReservationResponse> getStudentReservations(Long studentId, String requesterEmail, boolean isStaff) {
        if (!isStaff) {
            User requester = findUserByEmailOrThrow(requesterEmail);
            if (!requester.getId().equals(studentId)) {
                throw new AccessDeniedException("Students can only view their own reservations");
            }
        } else {
            User student = userRepository.findById(studentId)
                    .orElseThrow(() -> new ResourceNotFoundException("Student not found with id: " + studentId));
            if (student.getRole() != UserRole.STUDENT) {
                throw new InvalidReservationOperationException("User with id " + studentId + " is not a STUDENT");
            }
        }

        List<Reservation> reservations = reservationRepository.findByStudentIdWithDetails(studentId);
        expireOverdueReservations(reservations, LocalDate.now());
        return reservations.stream()
                .map(ReservationResponse::from)
                .toList();
    }

    @Transactional
    public ReservationResponse cancelReservation(Long id, String requesterEmail, boolean isStaff) {
        Reservation reservation = reservationRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation not found with id: " + id));

        verifyOwnershipOrStaff(reservation, requesterEmail, isStaff,
                "Students can only cancel their own reservations");

        if (reservation.getStatus() != ReservationStatus.PENDING) {
            throw new InvalidReservationOperationException("Only PENDING reservations can be cancelled");
        }
        if (isExpiredPending(reservation, LocalDate.now())) {
            throw new InvalidReservationOperationException("Cannot cancel an expired reservation");
        }

        reservation.setStatus(ReservationStatus.CANCELLED);
        return ReservationResponse.from(reservationRepository.save(reservation));
    }

    @Transactional
    public FulfillReservationResponse fulfillReservation(Long id, String staffEmail) {
        Reservation reservation = reservationRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation not found with id: " + id));

        if (reservation.getStatus() != ReservationStatus.PENDING) {
            throw new InvalidReservationOperationException("Only PENDING reservations can be fulfilled");
        }
        if (isExpiredPending(reservation, LocalDate.now())) {
            throw new InvalidReservationOperationException("Cannot fulfill an expired reservation");
        }

        BorrowingResponse borrowing = borrowingService.issueBook(
                new IssueBookRequest(reservation.getBook().getId(), reservation.getStudent().getId()),
                staffEmail
        );
        reservation.setStatus(ReservationStatus.FULFILLED);
        Reservation savedReservation = reservationRepository.save(reservation);

        return new FulfillReservationResponse(ReservationResponse.from(savedReservation), borrowing);
    }

    private void expireOverdueReservations(List<Reservation> reservations, LocalDate today) {
        List<Reservation> expired = new ArrayList<>();
        for (Reservation reservation : reservations) {
            if (isExpiredPending(reservation, today)) {
                reservation.setStatus(ReservationStatus.EXPIRED);
                expired.add(reservation);
            }
        }
        if (!expired.isEmpty()) {
            reservationRepository.saveAll(expired);
        }
    }

    private boolean isExpiredPending(Reservation reservation, LocalDate today) {
        return reservation.getStatus() == ReservationStatus.PENDING
                && reservation.getExpiryDate() != null
                && reservation.getExpiryDate().isBefore(today);
    }

    private void verifyOwnershipOrStaff(
            Reservation reservation,
            String requesterEmail,
            boolean isStaff,
            String deniedMessage
    ) {
        if (!isStaff && !reservation.getStudent().getEmail().equalsIgnoreCase(normalizeEmail(requesterEmail))) {
            throw new AccessDeniedException(deniedMessage);
        }
    }

    private User findUserByEmailOrThrow(String email) {
        if (email == null || email.trim().isEmpty()) {
            throw new AccessDeniedException("Authenticated user email is required");
        }
        String normalizedEmail = normalizeEmail(email);
        return userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with email: " + normalizedEmail));
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
