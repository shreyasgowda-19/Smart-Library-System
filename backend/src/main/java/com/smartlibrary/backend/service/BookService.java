package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.BookResponse;
import com.smartlibrary.backend.dto.CreateBookRequest;
import com.smartlibrary.backend.dto.UpdateBookRequest;
import com.smartlibrary.backend.entity.Book;
import com.smartlibrary.backend.exception.BookInUseException;
import com.smartlibrary.backend.exception.DuplicateIsbnException;
import com.smartlibrary.backend.exception.InvalidBookOperationException;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.repository.BookRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Business service handling book catalog creation, updates, retrieval, search, and safe deletion.
 */
@Service
public class BookService {

    private final BookRepository bookRepository;

    public BookService(BookRepository bookRepository) {
        this.bookRepository = bookRepository;
    }

    @Transactional
    public BookResponse createBook(CreateBookRequest request) {
        validateCopyCounts(request.totalCopies(), request.availableCopies());
        String normalizedIsbn = request.isbn().trim();
        if (bookRepository.existsByIsbnIgnoreCase(normalizedIsbn)) {
            throw new DuplicateIsbnException("A book with ISBN '" + normalizedIsbn + "' already exists");
        }

        Book book = new Book();
        applyFields(
                book,
                request.title(),
                request.author(),
                normalizedIsbn,
                request.publisher(),
                request.category(),
                request.totalCopies(),
                request.availableCopies()
        );
        return BookResponse.from(bookRepository.save(book));
    }

    @Transactional(readOnly = true)
    public List<BookResponse> getAllBooks() {
        return bookRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .map(BookResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public BookResponse getBookById(Long id) {
        return BookResponse.from(findBookOrThrow(id));
    }

    @Transactional
    public BookResponse updateBook(Long id, UpdateBookRequest request) {
        Book book = findBookOrThrow(id);
        validateCopyCounts(request.totalCopies(), request.availableCopies());

        String normalizedIsbn = request.isbn().trim();
        if (bookRepository.existsByIsbnIgnoreCaseAndIdNot(normalizedIsbn, id)) {
            throw new DuplicateIsbnException("A book with ISBN '" + normalizedIsbn + "' already exists");
        }

        applyFields(
                book,
                request.title(),
                request.author(),
                normalizedIsbn,
                request.publisher(),
                request.category(),
                request.totalCopies(),
                request.availableCopies()
        );
        return BookResponse.from(bookRepository.save(book));
    }

    @Transactional
    public void deleteBook(Long id) {
        Book book = findBookOrThrow(id);
        if (book.getAvailableCopies() < book.getTotalCopies()) {
            throw new BookInUseException(
                    "Cannot delete book '" + book.getTitle() + "' because one or more copies are currently issued"
            );
        }
        bookRepository.delete(book);
    }

    @Transactional(readOnly = true)
    public List<BookResponse> searchBooks(String query) {
        if (query == null || query.trim().isEmpty()) {
            throw new InvalidBookOperationException("Search query must not be empty");
        }
        return bookRepository.searchBooks(query.trim()).stream()
                .map(BookResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BookResponse> getAvailableBooks() {
        return bookRepository.findByAvailableCopiesGreaterThanOrderByTitleAsc(0).stream()
                .map(BookResponse::from)
                .toList();
    }

    private Book findBookOrThrow(Long id) {
        return bookRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + id));
    }

    private void validateCopyCounts(Integer totalCopies, Integer availableCopies) {
        if (totalCopies == null || totalCopies < 1) {
            throw new InvalidBookOperationException("Total copies must be at least 1");
        }
        if (availableCopies == null || availableCopies < 0) {
            throw new InvalidBookOperationException("Available copies cannot be negative");
        }
        if (availableCopies > totalCopies) {
            throw new InvalidBookOperationException("Available copies cannot exceed total copies");
        }
    }

    private void applyFields(
            Book book,
            String title,
            String author,
            String isbn,
            String publisher,
            String category,
            Integer totalCopies,
            Integer availableCopies
    ) {
        book.setTitle(title.trim());
        book.setAuthor(author.trim());
        book.setIsbn(isbn);
        book.setPublisher(normalizeOptional(publisher));
        book.setCategory(normalizeOptional(category));
        book.setTotalCopies(totalCopies);
        book.setAvailableCopies(availableCopies);
    }

    private String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
