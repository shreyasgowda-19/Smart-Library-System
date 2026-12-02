package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.config.CorsConfig;
import com.smartlibrary.backend.dto.BookResponse;
import com.smartlibrary.backend.dto.CreateBookRequest;
import com.smartlibrary.backend.dto.UpdateBookRequest;
import com.smartlibrary.backend.exception.BookInUseException;
import com.smartlibrary.backend.exception.DuplicateIsbnException;
import com.smartlibrary.backend.exception.GlobalExceptionHandler;
import com.smartlibrary.backend.exception.InvalidBookOperationException;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.security.SecurityConfig;
import com.smartlibrary.backend.service.BookService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BookController.class)
@Import({SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class})
class BookControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BookService bookService;

    private static final String VALID_BOOK_JSON = """
            {
              "title": "Clean Code",
              "author": "Robert C. Martin",
              "isbn": "978-0132350884",
              "publisher": "Prentice Hall",
              "category": "Software Engineering",
              "totalCopies": 5,
              "availableCopies": 5
            }
            """;

    @Test
    @WithMockUser(roles = "LIBRARIAN")
    void createBookAsLibrarianReturnsCreated() throws Exception {
        when(bookService.createBook(any(CreateBookRequest.class))).thenReturn(sampleBook(1L, 5, 5));

        mockMvc.perform(post("/api/books")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BOOK_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.isbn").value("978-0132350884"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void createBookWithDuplicateIsbnReturnsConflict() throws Exception {
        when(bookService.createBook(any(CreateBookRequest.class)))
                .thenThrow(new DuplicateIsbnException("A book with ISBN '978-0132350884' already exists"));

        mockMvc.perform(post("/api/books")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BOOK_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void createBookWithInvalidPayloadReturnsBadRequest() throws Exception {
        String invalidJson = """
                {
                  "title": "",
                  "author": "",
                  "isbn": "",
                  "totalCopies": 0,
                  "availableCopies": -1
                }
                """;

        mockMvc.perform(post("/api/books")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.title").exists())
                .andExpect(jsonPath("$.validationErrors.totalCopies").exists())
                .andExpect(jsonPath("$.validationErrors.availableCopies").exists());
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void createBookAsStudentReturnsForbidden() throws Exception {
        mockMvc.perform(post("/api/books")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BOOK_JSON))
                .andExpect(status().isForbidden());
    }

    @Test
    void getAllBooksUnauthenticatedReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/books"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void studentCanListGetSearchAndCheckAvailableBooks() throws Exception {
        BookResponse book = sampleBook(1L, 5, 3);
        when(bookService.getAllBooks()).thenReturn(List.of(book));
        when(bookService.getBookById(1L)).thenReturn(book);
        when(bookService.searchBooks("Clean")).thenReturn(List.of(book));
        when(bookService.getAvailableBooks()).thenReturn(List.of(book));

        mockMvc.perform(get("/api/books"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Clean Code"));

        mockMvc.perform(get("/api/books/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));

        mockMvc.perform(get("/api/books/search").param("query", "Clean"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].isbn").value("978-0132350884"));

        mockMvc.perform(get("/api/books/available"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].availableCopies").value(3));
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void searchBooksWithEmptyQueryReturnsBadRequest() throws Exception {
        when(bookService.searchBooks("")).thenThrow(new InvalidBookOperationException("Search query must not be empty"));

        mockMvc.perform(get("/api/books/search").param("query", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Search query must not be empty"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void updateBookReturnsUpdatedBook() throws Exception {
        when(bookService.updateBook(eq(1L), any(UpdateBookRequest.class))).thenReturn(sampleBook(1L, 5, 4));

        mockMvc.perform(put("/api/books/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BOOK_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableCopies").value(4));
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void updateAndDeleteBookAsStudentReturnForbidden() throws Exception {
        mockMvc.perform(put("/api/books/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BOOK_JSON))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/books/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "LIBRARIAN")
    void deleteEligibleBookReturnsNoContent() throws Exception {
        doNothing().when(bookService).deleteBook(1L);

        mockMvc.perform(delete("/api/books/1"))
                .andExpect(status().isNoContent());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void deleteIssuedBookReturnsConflict() throws Exception {
        doThrow(new BookInUseException("Cannot delete book 'Clean Code' because one or more copies are currently issued"))
                .when(bookService).deleteBook(1L);

        mockMvc.perform(delete("/api/books/1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void getMissingBookReturnsNotFound() throws Exception {
        when(bookService.getBookById(404L)).thenThrow(new ResourceNotFoundException("Book not found with id: 404"));

        mockMvc.perform(get("/api/books/404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    private BookResponse sampleBook(Long id, int totalCopies, int availableCopies) {
        return new BookResponse(
                id,
                "Clean Code",
                "Robert C. Martin",
                "978-0132350884",
                "Prentice Hall",
                "Software Engineering",
                totalCopies,
                availableCopies,
                Instant.now(),
                Instant.now()
        );
    }
}
