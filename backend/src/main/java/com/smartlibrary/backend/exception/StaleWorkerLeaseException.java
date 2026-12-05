package com.smartlibrary.backend.exception;

/**
 * Thrown when a webhook worker attempts to finalize an event whose lease expired or changed ownership.
 * Triggers full transaction rollback of any tentative payment or reconciliation writes.
 */
public class StaleWorkerLeaseException extends RuntimeException {

    public StaleWorkerLeaseException(String message) {
        super(message);
    }
}
