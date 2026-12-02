package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.BorrowingResponse;
import com.smartlibrary.backend.dto.CreateReservationRequest;
import com.smartlibrary.backend.dto.FulfillReservationResponse;
import com.smartlibrary.backend.dto.IssueBookRequest;
import com.smartlibrary.backend.dto.ReservationResponse;
import com.smartlibrary.backend.entity.Book;
import com.smartlibrary.backend.entity.BorrowingStatus;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReservationServiceTest {

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private BookRepository bookRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private BorrowingService borrowingService;

    @InjectMocks
    private ReservationService reservationService;

    @Test
    void createReservationCreatesPendingWithoutReducingAvailableCopies() {
        User student = buildUser(20L, "Stu One", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 5, 2);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(bookRepository.findById(30L)).thenReturn(Optional.of(book));
        when(reservationRepository.findByStudentIdAndBookIdAndStatus(20L, 30L, ReservationStatus.PENDING))
                .thenReturn(Optional.empty());
        when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> {
            Reservation saved = invocation.getArgument(0);
            saved.setId(200L);
            saved.setCreatedAt(Instant.now());
            saved.setUpdatedAt(Instant.now());
            return saved;
        });

        ReservationResponse response = reservationService.createReservation(
                new CreateReservationRequest(30L),
                "student@library.org"
        );

        assertEquals(200L, response.id());
        assertEquals(ReservationStatus.PENDING, response.status());
        assertEquals(LocalDate.now(), response.reservationDate());
        assertEquals(LocalDate.now().plusDays(7), response.expiryDate());
        assertEquals(2, book.getAvailableCopies());
        verify(bookRepository, never()).save(any());
    }

    @Test
    void createReservationRejectsDuplicateActivePendingReservation() {
        User student = buildUser(20L, "Stu One", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 5, 2);
        Reservation existing = buildReservation(200L, book, student,
                LocalDate.now(), LocalDate.now().plusDays(7), ReservationStatus.PENDING);

        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(bookRepository.findById(30L)).thenReturn(Optional.of(book));
        when(reservationRepository.findByStudentIdAndBookIdAndStatus(20L, 30L, ReservationStatus.PENDING))
                .thenReturn(Optional.of(existing));

        assertThrows(DuplicateReservationException.class,
                () -> reservationService.createReservation(new CreateReservationRequest(30L), "student@library.org"));
        verify(reservationRepository, never()).save(any());
    }

    @Test
    void createReservationThrowsWhenBookDoesNotExist() {
        User student = buildUser(20L, "Stu One", "student@library.org", UserRole.STUDENT);
        when(userRepository.findByEmailIgnoreCase("student@library.org")).thenReturn(Optional.of(student));
        when(bookRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> reservationService.createReservation(new CreateReservationRequest(999L), "student@library.org"));
    }

    @Test
    void createReservationRejectsNonStudent() {
        User librarian = buildUser(10L, "Lib User", "librarian@library.org", UserRole.LIBRARIAN);
        when(userRepository.findByEmailIgnoreCase("librarian@library.org")).thenReturn(Optional.of(librarian));

        assertThrows(AccessDeniedException.class,
                () -> reservationService.createReservation(new CreateReservationRequest(30L), "librarian@library.org"));
    }

    @Test
    void cancelReservationByOwnerMarksCancelled() {
        User student = buildUser(20L, "Stu One", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 5, 2);
        Reservation pending = buildReservation(200L, book, student,
                LocalDate.now(), LocalDate.now().plusDays(7), ReservationStatus.PENDING);

        when(reservationRepository.findByIdForUpdate(200L)).thenReturn(Optional.of(pending));
        when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ReservationResponse response = reservationService.cancelReservation(200L, "student@library.org", false);

        assertEquals(ReservationStatus.CANCELLED, response.status());
    }

    @Test
    void cancelReservationDeniesAnotherStudent() {
        User owner = buildUser(20L, "Stu One", "one@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 5, 2);
        Reservation pending = buildReservation(200L, book, owner,
                LocalDate.now(), LocalDate.now().plusDays(7), ReservationStatus.PENDING);

        when(reservationRepository.findByIdForUpdate(200L)).thenReturn(Optional.of(pending));

        assertThrows(AccessDeniedException.class,
                () -> reservationService.cancelReservation(200L, "two@library.org", false));
    }

    @Test
    void cancelReservationRejectsAlreadyFulfilledReservation() {
        User student = buildUser(20L, "Stu One", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 5, 2);
        Reservation fulfilled = buildReservation(200L, book, student,
                LocalDate.now(), LocalDate.now().plusDays(7), ReservationStatus.FULFILLED);

        when(reservationRepository.findByIdForUpdate(200L)).thenReturn(Optional.of(fulfilled));

        assertThrows(InvalidReservationOperationException.class,
                () -> reservationService.cancelReservation(200L, "student@library.org", false));
    }

    @Test
    void fulfillReservationIssuesBookAndMarksFulfilled() {
        User student = buildUser(20L, "Stu One", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 5, 2);
        Reservation pending = buildReservation(200L, book, student,
                LocalDate.now(), LocalDate.now().plusDays(7), ReservationStatus.PENDING);
        BorrowingResponse issued = new BorrowingResponse(
                100L, 30L, "Clean Code", "978-0132350884",
                20L, "Stu One", "student@library.org",
                10L, "Lib User", LocalDate.now(), LocalDate.now().plusDays(14),
                null, BorrowingStatus.ISSUED, Instant.now(), Instant.now()
        );

        when(reservationRepository.findByIdForUpdate(200L)).thenReturn(Optional.of(pending));
        when(borrowingService.issueBook(any(IssueBookRequest.class), eq("librarian@library.org")))
                .thenReturn(issued);
        when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> invocation.getArgument(0));

        FulfillReservationResponse response = reservationService.fulfillReservation(200L, "librarian@library.org");

        assertEquals(ReservationStatus.FULFILLED, response.reservation().status());
        assertEquals(100L, response.borrowing().id());
        assertEquals(BorrowingStatus.ISSUED, response.borrowing().status());
        verify(borrowingService).issueBook(
                argThat(req -> req.bookId().equals(30L) && req.studentId().equals(20L)),
                eq("librarian@library.org")
        );
    }

    @Test
    void fulfillReservationRejectsExpiredReservation() {
        User student = buildUser(20L, "Stu One", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 5, 2);
        Reservation expiredPending = buildReservation(200L, book, student,
                LocalDate.now().minusDays(10), LocalDate.now().minusDays(3), ReservationStatus.PENDING);

        when(reservationRepository.findByIdForUpdate(200L)).thenReturn(Optional.of(expiredPending));

        assertThrows(InvalidReservationOperationException.class,
                () -> reservationService.fulfillReservation(200L, "librarian@library.org"));
        verify(borrowingService, never()).issueBook(any(), any());
    }

    @Test
    void getPendingReservationsAutomaticallyExpiresPastDueReservations() {
        User student = buildUser(20L, "Stu One", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 5, 2);
        Reservation expired = buildReservation(201L, book, student,
                LocalDate.now().minusDays(10), LocalDate.now().minusDays(2), ReservationStatus.PENDING);
        Reservation active = buildReservation(202L, book, student,
                LocalDate.now(), LocalDate.now().plusDays(5), ReservationStatus.PENDING);

        when(reservationRepository.findByStatusWithDetails(ReservationStatus.PENDING))
                .thenReturn(List.of(expired, active));

        List<ReservationResponse> pending = reservationService.getPendingReservations();

        assertEquals(ReservationStatus.EXPIRED, expired.getStatus());
        assertEquals(1, pending.size());
        assertEquals(202L, pending.get(0).id());
        verify(reservationRepository).saveAll(argThat(list -> {
            int count = 0;
            for (Reservation ignored : list) {
                count++;
            }
            return count == 1;
        }));
    }

    @Test
    void studentCannotViewAnotherStudentsReservations() {
        User student = buildUser(20L, "Stu One", "one@library.org", UserRole.STUDENT);
        when(userRepository.findByEmailIgnoreCase("one@library.org")).thenReturn(Optional.of(student));

        assertThrows(AccessDeniedException.class,
                () -> reservationService.getStudentReservations(21L, "one@library.org", false));
    }

    private User buildUser(Long id, String name, String email, UserRole role) {
        User user = new User(name, email, "$2a$10$hashed", role);
        user.setId(id);
        return user;
    }

    private Book buildBook(Long id, String title, String isbn, int total, int available) {
        Book book = new Book(title, "Author", isbn, "Publisher", "Category", total, available);
        book.setId(id);
        return book;
    }

    private Reservation buildReservation(
            Long id,
            Book book,
            User student,
            LocalDate reservationDate,
            LocalDate expiryDate,
            ReservationStatus status
    ) {
        Reservation reservation = new Reservation(book, student, reservationDate, expiryDate, status);
        reservation.setId(id);
        reservation.setCreatedAt(Instant.now());
        reservation.setUpdatedAt(Instant.now());
        return reservation;
    }
}
