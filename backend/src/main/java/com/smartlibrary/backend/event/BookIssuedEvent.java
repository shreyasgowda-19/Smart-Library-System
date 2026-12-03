package com.smartlibrary.backend.event;

/**
 * Domain event published when a book borrowing record is created.
 */
public record BookIssuedEvent(Long borrowingId) {
}
