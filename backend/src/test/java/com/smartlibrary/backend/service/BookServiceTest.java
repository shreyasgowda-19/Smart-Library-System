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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;

import java.time.Instant;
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
class BookServiceTest {

    @Mock
    private BookRepository bookRepository;

    @InjectMocks
    private BookService bookService;

    @Test
    void createBookSavesAndReturnsBookResponse() {
        CreateBookRequest request = new CreateBookRequest(
                "  Clean Code  ",
                "  Robert C. Martin  ",
                "  978-0132350884 ",
                "  Prentice Hall ",
                "  ",
                5,
                5
        );

        when(bookRepository.existsByIsbnIgnoreCase("978-0132350884")).thenReturn(false);
        when(bookRepository.save(any(Book.class))).thenAnswer(invocation -> {
            Book saved = invocation.getArgument(0);
            saved.setId(1L);
            saved.setCreatedAt(Instant.now());
            saved.setUpdatedAt(Instant.now());
            return saved;
        });

        BookResponse response = bookService.createBook(request);

        ArgumentCaptor<Book> captor = ArgumentCaptor.forClass(Book.class);
        verify(bookRepository).save(captor.capture());
        Book saved = captor.getValue();

        assertEquals("Clean Code", saved.getTitle());
        assertEquals("Robert C. Martin", saved.getAuthor());
        assertEquals("978-0132350884", saved.getIsbn());
        assertEquals("Prentice Hall", saved.getPublisher());
        assertNull(saved.getCategory());
        assertEquals(1L, response.id());
        assertEquals(5, response.availableCopies());
    }

    @Test
    void createBookThrowsDuplicateIsbnWhenIsbnExists() {
        CreateBookRequest request = new CreateBookRequest(
                "Clean Code",
                "Robert C. Martin",
                "978-0132350884",
                "Prentice Hall",
                "Software",
                5,
                5
        );

        when(bookRepository.existsByIsbnIgnoreCase("978-0132350884")).thenReturn(true);

        assertThrows(DuplicateIsbnException.class, () -> bookService.createBook(request));
        verify(bookRepository, never()).save(any());
    }

    @Test
    void createBookRejectsWhenAvailableCopiesExceedTotalCopies() {
        CreateBookRequest request = new CreateBookRequest(
                "Clean Code",
                "Robert C. Martin",
                "978-0132350884",
                "Prentice Hall",
                "Software",
                3,
                4
        );

        assertThrows(InvalidBookOperationException.class, () -> bookService.createBook(request));
        verify(bookRepository, never()).save(any());
    }

    @Test
    void getAllBooksReturnsOrderedBooks() {
        Book book = buildBook(1L, "Clean Code", "Robert C. Martin", "978-0132350884", 5, 5);
        when(bookRepository.findAll(Sort.by(Sort.Direction.ASC, "id"))).thenReturn(List.of(book));

        List<BookResponse> books = bookService.getAllBooks();

        assertEquals(1, books.size());
        assertEquals("Clean Code", books.get(0).title());
    }

    @Test
    void getBookByIdThrowsWhenNotFound() {
        when(bookRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> bookService.getBookById(99L));
    }

    @Test
    void updateBookUpdatesDetailsWhenValid() {
        Book existing = buildBook(1L, "Old Title", "Old Author", "978-0132350884", 5, 3);
        UpdateBookRequest request = new UpdateBookRequest(
                "Clean Code",
                "Robert C. Martin",
                "978-0132350884",
                "Pearson",
                "Programming",
                6,
                4
        );

        when(bookRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(bookRepository.existsByIsbnIgnoreCaseAndIdNot("978-0132350884", 1L)).thenReturn(false);
        when(bookRepository.save(any(Book.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BookResponse response = bookService.updateBook(1L, request);

        assertEquals("Clean Code", response.title());
        assertEquals("Pearson", response.publisher());
        assertEquals(6, response.totalCopies());
        assertEquals(4, response.availableCopies());
    }

    @Test
    void updateBookRejectsDuplicateIsbnFromAnotherBook() {
        Book existing = buildBook(1L, "Book One", "Author", "111-1111111111", 3, 3);
        UpdateBookRequest request = new UpdateBookRequest(
                "Book One",
                "Author",
                "222-2222222222",
                null,
                null,
                3,
                3
        );

        when(bookRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(bookRepository.existsByIsbnIgnoreCaseAndIdNot("222-2222222222", 1L)).thenReturn(true);

        assertThrows(DuplicateIsbnException.class, () -> bookService.updateBook(1L, request));
        verify(bookRepository, never()).save(any());
    }

    @Test
    void deleteBookDeletesWhenNoCopiesAreIssued() {
        Book book = buildBook(1L, "Clean Code", "Robert C. Martin", "978-0132350884", 5, 5);
        when(bookRepository.findById(1L)).thenReturn(Optional.of(book));

        bookService.deleteBook(1L);

        verify(bookRepository).delete(book);
    }

    @Test
    void deleteBookThrowsWhenCopiesAreIssued() {
        Book book = buildBook(1L, "Clean Code", "Robert C. Martin", "978-0132350884", 5, 3);
        when(bookRepository.findById(1L)).thenReturn(Optional.of(book));

        assertThrows(BookInUseException.class, () -> bookService.deleteBook(1L));
        verify(bookRepository, never()).delete(any());
    }

    @Test
    void searchBooksRejectsEmptyQuery() {
        assertThrows(InvalidBookOperationException.class, () -> bookService.searchBooks("   "));
        verify(bookRepository, never()).searchBooks(any());
    }

    @Test
    void searchBooksReturnsMatchesForTrimmedQuery() {
        Book book = buildBook(1L, "Effective Java", "Joshua Bloch", "978-0134685991", 4, 2);
        when(bookRepository.searchBooks("Java")).thenReturn(List.of(book));

        List<BookResponse> results = bookService.searchBooks("  Java  ");

        assertEquals(1, results.size());
        assertEquals("Effective Java", results.get(0).title());
    }

    @Test
    void getAvailableBooksReturnsOnlyBooksWithAvailableCopies() {
        Book book = buildBook(1L, "Effective Java", "Joshua Bloch", "978-0134685991", 4, 2);
        when(bookRepository.findByAvailableCopiesGreaterThanOrderByTitleAsc(0)).thenReturn(List.of(book));

        List<BookResponse> results = bookService.getAvailableBooks();

        assertEquals(1, results.size());
        assertEquals(2, results.get(0).availableCopies());
    }

    private Book buildBook(Long id, String title, String author, String isbn, int total, int available) {
        Book book = new Book(title, author, isbn, "Publisher", "Category", total, available);
        book.setId(id);
        book.setCreatedAt(Instant.now());
        book.setUpdatedAt(Instant.now());
        return book;
    }
}
