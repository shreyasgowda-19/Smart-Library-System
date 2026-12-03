package com.smartlibrary.backend.event;

/**
 * Domain event published when a borrowed book is returned.
 */
public record BookReturnedEvent(Long borrowingId) {
}
