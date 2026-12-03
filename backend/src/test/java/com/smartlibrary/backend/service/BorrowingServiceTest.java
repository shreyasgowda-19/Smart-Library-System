package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.BorrowingResponse;
import com.smartlibrary.backend.dto.IssueBookRequest;
import com.smartlibrary.backend.entity.Book;
import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.entity.FinePaymentStatus;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.event.BookIssuedEvent;
import com.smartlibrary.backend.event.BookReturnedEvent;
import com.smartlibrary.backend.exception.BookUnavailableException;
import com.smartlibrary.backend.exception.BorrowingAlreadyReturnedException;
import com.smartlibrary.backend.exception.InvalidBorrowingOperationException;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.repository.BookRepository;
import com.smartlibrary.backend.repository.BorrowingRepository;
import com.smartlibrary.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BorrowingServiceTest {

    @Mock
    private BorrowingRepository borrowingRepository;

    @Mock
    private BookRepository bookRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private BorrowingService borrowingService;

    @Test
    void issueBookDecrementsAvailableCopiesAndSets14DayDueDate() {
        User librarian = buildUser(10L, "Lib User", "librarian@library.org", UserRole.LIBRARIAN);
        User student = buildUser(20L, "Stu User", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 3, 2);

        when(userRepository.findByEmailIgnoreCase("librarian@library.org")).thenReturn(Optional.of(librarian));
        when(userRepository.findById(20L)).thenReturn(Optional.of(student));
        when(bookRepository.findByIdForUpdate(30L)).thenReturn(Optional.of(book));
        when(bookRepository.save(any(Book.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(borrowingRepository.save(any(Borrowing.class))).thenAnswer(invocation -> {
            Borrowing saved = invocation.getArgument(0);
            saved.setId(100L);
            saved.setCreatedAt(Instant.now());
            saved.setUpdatedAt(Instant.now());
            return saved;
        });

        BorrowingResponse response = borrowingService.issueBook(
                new IssueBookRequest(30L, 20L),
                "librarian@library.org"
        );

        assertEquals(1, book.getAvailableCopies());
        assertEquals(100L, response.id());
        assertEquals(BorrowingStatus.ISSUED, response.status());
        assertEquals(LocalDate.now(), response.issueDate());
        assertEquals(LocalDate.now().plusDays(14), response.dueDate());
        assertNull(response.returnDate());
        verify(bookRepository).findByIdForUpdate(30L);
        verify(eventPublisher).publishEvent(new BookIssuedEvent(100L));
    }

    @Test
    void issueBookThrowsWhenNoAvailableCopies() {
        User librarian = buildUser(10L, "Lib User", "librarian@library.org", UserRole.LIBRARIAN);
        User student = buildUser(20L, "Stu User", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 3, 0);

        when(userRepository.findByEmailIgnoreCase("librarian@library.org")).thenReturn(Optional.of(librarian));
        when(userRepository.findById(20L)).thenReturn(Optional.of(student));
        when(bookRepository.findByIdForUpdate(30L)).thenReturn(Optional.of(book));

        assertThrows(BookUnavailableException.class,
                () -> borrowingService.issueBook(new IssueBookRequest(30L, 20L), "librarian@library.org"));
        verify(borrowingRepository, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void issueBookThrowsWhenStudentIdIsInvalid() {
        User librarian = buildUser(10L, "Lib User", "librarian@library.org", UserRole.LIBRARIAN);
        when(userRepository.findByEmailIgnoreCase("librarian@library.org")).thenReturn(Optional.of(librarian));
        when(userRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> borrowingService.issueBook(new IssueBookRequest(30L, 999L), "librarian@library.org"));
    }

    @Test
    void issueBookThrowsWhenTargetUserIsNotStudent() {
        User librarian = buildUser(10L, "Lib User", "librarian@library.org", UserRole.LIBRARIAN);
        User anotherLibrarian = buildUser(21L, "Other Lib", "other@library.org", UserRole.LIBRARIAN);

        when(userRepository.findByEmailIgnoreCase("librarian@library.org")).thenReturn(Optional.of(librarian));
        when(userRepository.findById(21L)).thenReturn(Optional.of(anotherLibrarian));

        assertThrows(InvalidBorrowingOperationException.class,
                () -> borrowingService.issueBook(new IssueBookRequest(30L, 21L), "librarian@library.org"));
    }

    @Test
    void issueBookThrowsWhenBookIdIsInvalid() {
        User librarian = buildUser(10L, "Lib User", "librarian@library.org", UserRole.LIBRARIAN);
        User student = buildUser(20L, "Stu User", "student@library.org", UserRole.STUDENT);

        when(userRepository.findByEmailIgnoreCase("librarian@library.org")).thenReturn(Optional.of(librarian));
        when(userRepository.findById(20L)).thenReturn(Optional.of(student));
        when(bookRepository.findByIdForUpdate(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> borrowingService.issueBook(new IssueBookRequest(999L, 20L), "librarian@library.org"));
    }

    @Test
    void returnBookIncrementsAvailableCopiesAndMarksReturned() {
        User librarian = buildUser(10L, "Lib User", "librarian@library.org", UserRole.LIBRARIAN);
        User student = buildUser(20L, "Stu User", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 3, 2);
        Borrowing borrowing = buildBorrowing(100L, book, student, librarian,
                LocalDate.now().minusDays(5), LocalDate.now().plusDays(9), null, BorrowingStatus.ISSUED);

        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(borrowing));
        when(bookRepository.findByIdForUpdate(30L)).thenReturn(Optional.of(book));
        when(bookRepository.save(any(Book.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(borrowingRepository.save(any(Borrowing.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BorrowingResponse response = borrowingService.returnBook(100L);

        assertEquals(3, book.getAvailableCopies());
        assertEquals(BorrowingStatus.RETURNED, response.status());
        assertEquals(LocalDate.now(), response.returnDate());
        assertEquals(new BigDecimal("0.00"), borrowing.getFineAmount());
        assertEquals(FinePaymentStatus.NONE, borrowing.getFinePaymentStatus());
        verify(eventPublisher).publishEvent(new BookReturnedEvent(100L));
    }

    @Test
    void returnLateBookCalculatesAndStoresUnpaidFine() {
        User librarian = buildUser(10L, "Lib User", "librarian@library.org", UserRole.LIBRARIAN);
        User student = buildUser(20L, "Stu User", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 3, 2);
        Borrowing overdue = buildBorrowing(101L, book, student, librarian,
                LocalDate.now().minusDays(18), LocalDate.now().minusDays(4), null, BorrowingStatus.ISSUED);

        when(borrowingRepository.findByIdForUpdate(101L)).thenReturn(Optional.of(overdue));
        when(bookRepository.findByIdForUpdate(30L)).thenReturn(Optional.of(book));
        when(bookRepository.save(any(Book.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(borrowingRepository.save(any(Borrowing.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BorrowingResponse response = borrowingService.returnBook(101L);

        assertEquals(BorrowingStatus.RETURNED, response.status());
        assertEquals(new BigDecimal("20.00"), overdue.getFineAmount());
        assertEquals(FinePaymentStatus.UNPAID, overdue.getFinePaymentStatus());
    }

    @Test
    void returnBookPreventsDuplicateReturn() {
        User librarian = buildUser(10L, "Lib User", "librarian@library.org", UserRole.LIBRARIAN);
        User student = buildUser(20L, "Stu User", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 3, 3);
        Borrowing returned = buildBorrowing(100L, book, student, librarian,
                LocalDate.now().minusDays(10), LocalDate.now().plusDays(4), LocalDate.now().minusDays(1), BorrowingStatus.RETURNED);

        when(borrowingRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(returned));

        assertThrows(BorrowingAlreadyReturnedException.class, () -> borrowingService.returnBook(100L));
        verify(bookRepository, never()).save(any());
        verify(borrowingRepository, never()).save(any());
    }

    @Test
    void getOverdueBorrowingsMarksPastDueIssuedRecordsAsOverdue() {
        User librarian = buildUser(10L, "Lib User", "librarian@library.org", UserRole.LIBRARIAN);
        User student = buildUser(20L, "Stu User", "student@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 3, 2);
        Borrowing overdue = buildBorrowing(101L, book, student, librarian,
                LocalDate.now().minusDays(20), LocalDate.now().minusDays(6), null, BorrowingStatus.ISSUED);

        when(borrowingRepository.findOverdueBorrowings(LocalDate.now())).thenReturn(List.of(overdue));

        List<BorrowingResponse> results = borrowingService.getOverdueBorrowings();

        assertEquals(1, results.size());
        assertEquals(BorrowingStatus.OVERDUE, results.get(0).status());
    }

    @Test
    void studentCannotViewAnotherStudentsBorrowingHistory() {
        User studentOne = buildUser(20L, "Stu One", "one@library.org", UserRole.STUDENT);
        when(userRepository.findByEmailIgnoreCase("one@library.org")).thenReturn(Optional.of(studentOne));

        assertThrows(AccessDeniedException.class,
                () -> borrowingService.getStudentBorrowings(21L, "one@library.org", false));
    }

    @Test
    void studentCannotViewAnotherStudentsBorrowingById() {
        User librarian = buildUser(10L, "Lib User", "librarian@library.org", UserRole.LIBRARIAN);
        User otherStudent = buildUser(21L, "Stu Two", "two@library.org", UserRole.STUDENT);
        Book book = buildBook(30L, "Clean Code", "978-0132350884", 3, 2);
        Borrowing borrowing = buildBorrowing(100L, book, otherStudent, librarian,
                LocalDate.now().minusDays(2), LocalDate.now().plusDays(12), null, BorrowingStatus.ISSUED);

        when(borrowingRepository.findWithDetailsById(100L)).thenReturn(Optional.of(borrowing));

        assertThrows(AccessDeniedException.class,
                () -> borrowingService.getBorrowingById(100L, "one@library.org", false));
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

    private Borrowing buildBorrowing(
            Long id,
            Book book,
            User student,
            User issuedBy,
            LocalDate issueDate,
            LocalDate dueDate,
            LocalDate returnDate,
            BorrowingStatus status
    ) {
        Borrowing borrowing = new Borrowing(book, student, issuedBy, issueDate, dueDate, status);
        borrowing.setId(id);
        borrowing.setReturnDate(returnDate);
        borrowing.setCreatedAt(Instant.now());
        borrowing.setUpdatedAt(Instant.now());
        return borrowing;
    }
}
