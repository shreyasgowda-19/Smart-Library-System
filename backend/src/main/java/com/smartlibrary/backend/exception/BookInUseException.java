package com.smartlibrary.backend.exception;

/**
 * Thrown when attempting to delete a book that currently has issued copies.
 */
public class BookInUseException extends RuntimeException {

    public BookInUseException(String message) {
        super(message);
    }
}
