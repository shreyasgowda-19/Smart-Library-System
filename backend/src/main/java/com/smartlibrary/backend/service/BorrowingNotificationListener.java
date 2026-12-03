package com.smartlibrary.backend.service;

import com.smartlibrary.backend.event.BookIssuedEvent;
import com.smartlibrary.backend.event.BookReturnedEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends borrowing and return confirmation emails only after database transactions commit.
 */
@Component
public class BorrowingNotificationListener {

    private final NotificationService notificationService;

    public BorrowingNotificationListener(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBookIssued(BookIssuedEvent event) {
        if (event != null && event.borrowingId() != null) {
            notificationService.sendBorrowingConfirmation(event.borrowingId());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBookReturned(BookReturnedEvent event) {
        if (event != null && event.borrowingId() != null) {
            notificationService.sendReturnConfirmation(event.borrowingId());
        }
    }
}
