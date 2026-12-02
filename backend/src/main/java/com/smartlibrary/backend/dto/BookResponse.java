package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.Book;

import java.time.Instant;

/**
 * Public response payload for book details.
 */
public record BookResponse(
        Long id,
        String title,
        String author,
        String isbn,
        String publisher,
        String category,
        Integer totalCopies,
        Integer availableCopies,
        Instant createdAt,
        Instant updatedAt
) {

    public static BookResponse from(Book book) {
        return new BookResponse(
                book.getId(),
                book.getTitle(),
                book.getAuthor(),
                book.getIsbn(),
                book.getPublisher(),
                book.getCategory(),
                book.getTotalCopies(),
                book.getAvailableCopies(),
                book.getCreatedAt(),
                book.getUpdatedAt()
        );
    }
}
