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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/**
 * Business service handling transactional book issuing, returns, and borrowing queries.
 */
@Service
public class BorrowingService {

    public static final int DEFAULT_BORROWING_DAYS = 14;

    private final BorrowingRepository borrowingRepository;
    private final BookRepository bookRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final BigDecimal dailyFineRate;

    public BorrowingService(
            BorrowingRepository borrowingRepository,
            BookRepository bookRepository,
            UserRepository userRepository
    ) {
        this(borrowingRepository, bookRepository, userRepository, null, FineCalculator.DEFAULT_DAILY_RATE);
    }

    @Autowired
    public BorrowingService(
            BorrowingRepository borrowingRepository,
            BookRepository bookRepository,
            UserRepository userRepository,
            ApplicationEventPublisher eventPublisher,
            @Value("${app.fines.daily-rate:5.00}") BigDecimal dailyFineRate
    ) {
        this.borrowingRepository = borrowingRepository;
        this.bookRepository = bookRepository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
        this.dailyFineRate = FineCalculator.normalizeDailyRate(dailyFineRate);
    }

    @Transactional
    public BorrowingResponse issueBook(IssueBookRequest request, String issuerEmail) {
        User issuedBy = findUserByEmailOrThrow(issuerEmail);
        User student = userRepository.findById(request.studentId())
                .orElseThrow(() -> new ResourceNotFoundException("Student not found with id: " + request.studentId()));

        if (student.getRole() != UserRole.STUDENT) {
            throw new InvalidBorrowingOperationException("Only STUDENT accounts can borrow books");
        }

        Book book = bookRepository.findByIdForUpdate(request.bookId())
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + request.bookId()));

        if (book.getAvailableCopies() <= 0) {
            throw new BookUnavailableException("No available copies remaining for book: " + book.getTitle());
        }

        LocalDate today = LocalDate.now();
        LocalDate dueDate = (request.dueDate() != null)
                ? request.dueDate()
                : today.plusDays(DEFAULT_BORROWING_DAYS);
        if (dueDate.isBefore(today)) {
            throw new InvalidBorrowingOperationException("Due date cannot be before issue date");
        }

        book.setAvailableCopies(book.getAvailableCopies() - 1);
        bookRepository.save(book);

        Borrowing borrowing = new Borrowing(
                book,
                student,
                issuedBy,
                today,
                dueDate,
                BorrowingStatus.ISSUED
        );
        borrowing.setFineAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        borrowing.setFinePaymentStatus(FinePaymentStatus.NONE);
        Borrowing saved = borrowingRepository.save(borrowing);
        if (eventPublisher != null) {
            eventPublisher.publishEvent(new BookIssuedEvent(saved.getId()));
        }
        return BorrowingResponse.from(saved, today);
    }

    @Transactional
    public BorrowingResponse returnBook(Long borrowingId) {
        Borrowing borrowing = borrowingRepository.findByIdForUpdate(borrowingId)
                .orElseThrow(() -> new ResourceNotFoundException("Borrowing record not found with id: " + borrowingId));

        if (borrowing.getStatus() == BorrowingStatus.RETURNED || borrowing.getReturnDate() != null) {
            throw new BorrowingAlreadyReturnedException("Borrowing record " + borrowingId + " has already been returned");
        }

        Book book = bookRepository.findByIdForUpdate(borrowing.getBook().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + borrowing.getBook().getId()));

        if (book.getAvailableCopies() >= book.getTotalCopies()) {
            throw new InvalidBorrowingOperationException("Available copies cannot exceed total copies for book: " + book.getTitle());
        }

        LocalDate today = LocalDate.now();
        book.setAvailableCopies(book.getAvailableCopies() + 1);
        bookRepository.save(book);

        borrowing.setReturnDate(today);
        borrowing.setStatus(BorrowingStatus.RETURNED);
        FineCalculator.applyFineIfNeeded(borrowing, today, dailyFineRate);
        Borrowing saved = borrowingRepository.save(borrowing);
        if (eventPublisher != null) {
            eventPublisher.publishEvent(new BookReturnedEvent(saved.getId()));
        }
        return BorrowingResponse.from(saved, today);
    }

    @Transactional(readOnly = true)
    public List<BorrowingResponse> getAllBorrowings() {
        LocalDate today = LocalDate.now();
        return borrowingRepository.findAllWithDetails().stream()
                .map(borrowing -> BorrowingResponse.from(borrowing, today))
                .toList();
    }

    @Transactional(readOnly = true)
    public BorrowingResponse getBorrowingById(Long id, String requesterEmail, boolean isStaff) {
        Borrowing borrowing = borrowingRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Borrowing record not found with id: " + id));

        if (!isStaff && !borrowing.getStudent().getEmail().equalsIgnoreCase(normalizeEmail(requesterEmail))) {
            throw new AccessDeniedException("Students can only view their own borrowing records");
        }

        return BorrowingResponse.from(borrowing, LocalDate.now());
    }

    @Transactional(readOnly = true)
    public List<BorrowingResponse> getStudentBorrowings(Long studentId, String requesterEmail, boolean isStaff) {
        if (!isStaff) {
            User requester = findUserByEmailOrThrow(requesterEmail);
            if (!requester.getId().equals(studentId)) {
                throw new AccessDeniedException("Students can only view their own borrowing history");
            }
        } else {
            User student = userRepository.findById(studentId)
                    .orElseThrow(() -> new ResourceNotFoundException("Student not found with id: " + studentId));
            if (student.getRole() != UserRole.STUDENT) {
                throw new InvalidBorrowingOperationException("User with id " + studentId + " is not a STUDENT");
            }
        }

        LocalDate today = LocalDate.now();
        return borrowingRepository.findByStudentIdWithDetails(studentId).stream()
                .map(borrowing -> BorrowingResponse.from(borrowing, today))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BorrowingResponse> getOverdueBorrowings() {
        LocalDate today = LocalDate.now();
        return borrowingRepository.findOverdueBorrowings(today).stream()
                .map(borrowing -> BorrowingResponse.from(borrowing, today))
                .toList();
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
