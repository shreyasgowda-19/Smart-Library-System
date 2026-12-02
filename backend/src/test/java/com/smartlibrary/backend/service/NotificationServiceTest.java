package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.NotificationRunResponse;
import com.smartlibrary.backend.entity.Book;
import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.entity.NotificationLog;
import com.smartlibrary.backend.entity.NotificationType;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.repository.BorrowingRepository;
import com.smartlibrary.backend.repository.NotificationLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private BorrowingRepository borrowingRepository;

    @Mock
    private NotificationLogRepository notificationLogRepository;

    @Mock
    private ObjectProvider<JavaMailSender> mailSenderProvider;

    @Mock
    private JavaMailSender javaMailSender;

    @Test
    void skipsNotificationsGracefullyWhenSmtpIsNotConfigured() {
        NotificationService service = new NotificationService(
                borrowingRepository,
                notificationLogRepository,
                mailSenderProvider,
                "",
                "no-reply@smartlibrary.local",
                2,
                new BigDecimal("5.00")
        );

        NotificationRunResponse response = service.processDueAndOverdueNotifications();

        assertFalse(response.smtpConfigured());
        assertEquals(0, response.dueSoonRemindersSent());
        assertEquals(0, response.overdueNoticesSent());
        verify(borrowingRepository, never()).findDueSoonBorrowings(any(), any());
        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void sendsDueSoonAndOverdueNotificationsAndPreventsDuplicates() {
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);

        Borrowing dueSoon = buildBorrowing(1L, LocalDate.now().plusDays(1));
        Borrowing overdue = buildBorrowing(2L, LocalDate.now().minusDays(3));

        when(borrowingRepository.findDueSoonBorrowings(any(), any())).thenReturn(List.of(dueSoon));
        when(borrowingRepository.findOverdueBorrowings(any())).thenReturn(List.of(overdue));
        when(notificationLogRepository.existsByBorrowingIdAndNotificationType(1L, NotificationType.DUE_SOON_REMINDER))
                .thenReturn(false)
                .thenReturn(true);
        when(notificationLogRepository.existsByBorrowingIdAndNotificationType(2L, NotificationType.OVERDUE_NOTICE))
                .thenReturn(false)
                .thenReturn(true);

        NotificationService service = new NotificationService(
                borrowingRepository,
                notificationLogRepository,
                mailSenderProvider,
                "smtp.example.com",
                "no-reply@smartlibrary.local",
                2,
                new BigDecimal("5.00")
        );

        NotificationRunResponse firstRun = service.processDueAndOverdueNotifications();
        assertTrue(firstRun.smtpConfigured());
        assertEquals(1, firstRun.dueSoonRemindersSent());
        assertEquals(1, firstRun.overdueNoticesSent());
        assertEquals(0, firstRun.skippedCount());

        NotificationRunResponse secondRun = service.processDueAndOverdueNotifications();
        assertEquals(0, secondRun.dueSoonRemindersSent());
        assertEquals(0, secondRun.overdueNoticesSent());
        assertEquals(2, secondRun.skippedCount());

        verify(javaMailSender, times(2)).send(any(SimpleMailMessage.class));
        verify(notificationLogRepository, times(2)).save(any(NotificationLog.class));
    }

    @Test
    void continuesWithoutCrashingWhenMailDeliveryFails() {
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);

        Borrowing overdue = buildBorrowing(2L, LocalDate.now().minusDays(3));
        when(borrowingRepository.findDueSoonBorrowings(any(), any())).thenReturn(List.of());
        when(borrowingRepository.findOverdueBorrowings(any())).thenReturn(List.of(overdue));
        when(notificationLogRepository.existsByBorrowingIdAndNotificationType(2L, NotificationType.OVERDUE_NOTICE))
                .thenReturn(false);
        doThrow(new MailSendException("SMTP unavailable")).when(javaMailSender).send(any(SimpleMailMessage.class));

        NotificationService service = new NotificationService(
                borrowingRepository,
                notificationLogRepository,
                mailSenderProvider,
                "smtp.example.com",
                "no-reply@smartlibrary.local",
                2,
                new BigDecimal("5.00")
        );

        NotificationRunResponse response = service.processDueAndOverdueNotifications();

        assertTrue(response.smtpConfigured());
        assertEquals(0, response.overdueNoticesSent());
        assertEquals(1, response.skippedCount());
        verify(notificationLogRepository, never()).save(any(NotificationLog.class));
    }

    private Borrowing buildBorrowing(Long id, LocalDate dueDate) {
        Book book = new Book("Clean Code", "Robert C. Martin", "978-0132350884", "Prentice Hall", "Software", 5, 4);
        book.setId(30L);
        User student = new User("Rahul Sharma", "rahul@student.com", "$2a$10$hash", UserRole.STUDENT);
        student.setId(2L);
        User librarian = new User("Lib User", "lib@library.org", "$2a$10$hash", UserRole.LIBRARIAN);
        librarian.setId(10L);

        Borrowing borrowing = new Borrowing(book, student, librarian, dueDate.minusDays(14), dueDate, BorrowingStatus.ISSUED);
        borrowing.setId(id);
        return borrowing;
    }
}
