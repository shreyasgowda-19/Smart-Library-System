package com.smartlibrary.backend.service;

import com.smartlibrary.backend.event.BookIssuedEvent;
import com.smartlibrary.backend.event.BookReturnedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class BorrowingNotificationListenerTest {

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private BorrowingNotificationListener listener;

    @Test
    void listenerMethodsTriggerAfterCommitOnly() throws NoSuchMethodException {
        Method issuedMethod = BorrowingNotificationListener.class.getMethod("onBookIssued", BookIssuedEvent.class);
        Method returnedMethod = BorrowingNotificationListener.class.getMethod("onBookReturned", BookReturnedEvent.class);

        TransactionalEventListener issuedAnnotation = issuedMethod.getAnnotation(TransactionalEventListener.class);
        TransactionalEventListener returnedAnnotation = returnedMethod.getAnnotation(TransactionalEventListener.class);

        assertNotNull(issuedAnnotation);
        assertNotNull(returnedAnnotation);
        assertEquals(TransactionPhase.AFTER_COMMIT, issuedAnnotation.phase());
        assertEquals(TransactionPhase.AFTER_COMMIT, returnedAnnotation.phase());
    }

    @Test
    void onBookIssuedDelegatesToSendBorrowingConfirmation() {
        listener.onBookIssued(new BookIssuedEvent(42L));
        verify(notificationService).sendBorrowingConfirmation(42L);
    }

    @Test
    void onBookReturnedDelegatesToSendReturnConfirmation() {
        listener.onBookReturned(new BookReturnedEvent(42L));
        verify(notificationService).sendReturnConfirmation(42L);
    }
}
