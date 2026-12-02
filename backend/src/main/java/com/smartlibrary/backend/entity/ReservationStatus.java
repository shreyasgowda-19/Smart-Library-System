package com.smartlibrary.backend.entity;

/**
 * Lifecycle status of a book reservation.
 */
public enum ReservationStatus {
    PENDING,
    FULFILLED,
    CANCELLED,
    EXPIRED
}
