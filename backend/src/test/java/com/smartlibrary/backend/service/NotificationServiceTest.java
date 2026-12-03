package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.NotificationRunResponse;
import com.smartlibrary.backend.entity.Book;
import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.entity.FinePaymentStatus;
import com.smartlibrary.backend.entity.NotificationDeliveryStatus;
import com.smartlibrary.backend.entity.NotificationLog;
import com.smartlibrary.backend.entity.NotificationType;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.repository.BorrowingRepository;
import com.smartlibrary.backend.repository.NotificationLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

    private NotificationService createService(String mailHost) {
        return new NotificationService(
                borrowingRepository,
                notificationLogRepository,
                mailSenderProvider,
                mailHost,
                "no-reply@smartlibrary.local",
                5,
                new BigDecimal("5.00")
        );
    }

    @Test
    void skipsNotificationsGracefullyWhenSmtpIsNotConfigured() {
        NotificationService service = createService("");

        NotificationRunResponse response = service.processDueAndOverdueNotifications(LocalDate.now());

        assertFalse(response.smtpConfigured());
        assertEquals(0, response.dueSoonRemindersSent());
        assertEquals(0, response.overdueNoticesSent());
        verify(borrowingRepository, never()).findDueSoonBorrowings(any(), any());
        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void sendsBorrowingConfirmationWithRequiredDetails() {
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);
        LocalDate issueDate = LocalDate.of(2026, 12, 3);
        LocalDate dueDate = issueDate.plusDays(14);
        Borrowing borrowing = buildBorrowing(10L, "rahul@student.com", issueDate, dueDate, null, BorrowingStatus.ISSUED);

        when(borrowingRepository.findWithDetailsById(10L)).thenReturn(Optional.of(borrowing));
        when(notificationLogRepository.existsByBorrowingIdAndNotificationTypeAndNotificationDateAndDeliveryStatus(
                eq(10L), eq(NotificationType.BORROWING_CONFIRMATION), any(LocalDate.class), eq(NotificationDeliveryStatus.SENT)))
                .thenReturn(false);

        boolean sent = createService("smtp.gmail.com").sendBorrowingConfirmation(10L);

        assertTrue(sent);
        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(mailCaptor.capture());
        String body = mailCaptor.getValue().getText();
        assertTrue(body.contains("Rahul Sharma"));
        assertTrue(body.contains("Clean Code"));
        assertTrue(body.contains(issueDate.toString()));
        assertTrue(body.contains(dueDate.toString()));
        assertTrue(body.contains("confirmed"));

        ArgumentCaptor<NotificationLog> logCaptor = ArgumentCaptor.forClass(NotificationLog.class);
        verify(notificationLogRepository).save(logCaptor.capture());
        assertEquals(NotificationType.BORROWING_CONFIRMATION, logCaptor.getValue().getNotificationType());
        assertEquals(NotificationDeliveryStatus.SENT, logCaptor.getValue().getDeliveryStatus());
    }

    @Test
    void sendsReturnConfirmationWithFineDetails() {
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);
        LocalDate issueDate = LocalDate.of(2026, 11, 1);
        LocalDate dueDate = LocalDate.of(2026, 11, 15);
        LocalDate returnDate = LocalDate.of(2026, 11, 18);
        Borrowing returned = buildBorrowing(11L, "rahul@student.com", issueDate, dueDate, returnDate, BorrowingStatus.RETURNED);
        returned.setFineAmount(new BigDecimal("15.00"));
        returned.setFinePaymentStatus(FinePaymentStatus.UNPAID);

        when(borrowingRepository.findWithDetailsById(11L)).thenReturn(Optional.of(returned));
        when(notificationLogRepository.existsByBorrowingIdAndNotificationTypeAndNotificationDateAndDeliveryStatus(
                eq(11L), eq(NotificationType.RETURN_CONFIRMATION), any(LocalDate.class), eq(NotificationDeliveryStatus.SENT)))
                .thenReturn(false);

        boolean sent = createService("smtp.gmail.com").sendReturnConfirmation(11L);

        assertTrue(sent);
        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(javaMailSender).send(mailCaptor.capture());
        String body = mailCaptor.getValue().getText();
        assertTrue(body.contains("Rahul Sharma"));
        assertTrue(body.contains("Clean Code"));
        assertTrue(body.contains(returnDate.toString()));
        assertTrue(body.contains("15.00"));
        assertTrue(body.contains("UNPAID"));
    }

    @Test
    void sendsContinuousDailyRemindersFromFiveDaysBeforeThroughOverdueAndPreventsSameDayDuplicates() {
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);
        LocalDate dueDate = LocalDate.of(2026, 12, 10);
        LocalDate issueDate = dueDate.minusDays(14);
        Borrowing borrowing = buildBorrowing(12L, "rahul@student.com", issueDate, dueDate, null, BorrowingStatus.ISSUED);

        NotificationService service = createService("smtp.gmail.com");

        // Days -5, -4, -3, -2, -1
        for (int daysBefore = 5; daysBefore >= 1; daysBefore--) {
            LocalDate currentDay = dueDate.minusDays(daysBefore);
            when(borrowingRepository.findDueSoonBorrowings(currentDay, currentDay.plusDays(5)))
                    .thenReturn(List.of(borrowing));
            when(borrowingRepository.findDueTodayBorrowings(currentDay)).thenReturn(List.of());
            when(borrowingRepository.findOverdueBorrowings(currentDay)).thenReturn(List.of());
            when(notificationLogRepository.existsByBorrowingIdAndNotificationTypeAndNotificationDateAndDeliveryStatus(
                    12L, NotificationType.DUE_SOON_REMINDER, currentDay, NotificationDeliveryStatus.SENT))
                    .thenReturn(false)
                    .thenReturn(true);

            NotificationRunResponse firstRun = service.processDueAndOverdueNotifications(currentDay);
            assertEquals(1, firstRun.dueSoonRemindersSent());

            // Same-day duplicate run is blocked
            NotificationRunResponse duplicateRun = service.processDueAndOverdueNotifications(currentDay);
            assertEquals(0, duplicateRun.dueSoonRemindersSent());
            assertEquals(1, duplicateRun.skippedCount());
        }

        // Due date (day 0)
        when(borrowingRepository.findDueSoonBorrowings(dueDate, dueDate.plusDays(5))).thenReturn(List.of());
        when(borrowingRepository.findDueTodayBorrowings(dueDate)).thenReturn(List.of(borrowing));
        when(borrowingRepository.findOverdueBorrowings(dueDate)).thenReturn(List.of());
        when(notificationLogRepository.existsByBorrowingIdAndNotificationTypeAndNotificationDateAndDeliveryStatus(
                12L, NotificationType.DUE_DATE_REMINDER, dueDate, NotificationDeliveryStatus.SENT))
                .thenReturn(false);

        NotificationRunResponse dueDayRun = service.processDueAndOverdueNotifications(dueDate);
        assertEquals(1, dueDayRun.dueSoonRemindersSent());

        // Overdue day +1 and +2
        LocalDate overdueDay1 = dueDate.plusDays(1);
        when(borrowingRepository.findDueSoonBorrowings(overdueDay1, overdueDay1.plusDays(5))).thenReturn(List.of());
        when(borrowingRepository.findDueTodayBorrowings(overdueDay1)).thenReturn(List.of());
        when(borrowingRepository.findOverdueBorrowings(overdueDay1)).thenReturn(List.of(borrowing));
        when(notificationLogRepository.existsByBorrowingIdAndNotificationTypeAndNotificationDateAndDeliveryStatus(
                12L, NotificationType.OVERDUE_NOTICE, overdueDay1, NotificationDeliveryStatus.SENT))
                .thenReturn(false);

        NotificationRunResponse overdueRun1 = service.processDueAndOverdueNotifications(overdueDay1);
        assertEquals(1, overdueRun1.overdueNoticesSent());

        // 5 due-soon + 1 due-today + 1 overdue = 7 emails sent total across those days
        verify(javaMailSender, times(7)).send(any(SimpleMailMessage.class));
    }

    @Test
    void stopsAllRemindersImmediatelyOnceBookIsReturned() {
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);
        LocalDate today = LocalDate.of(2026, 12, 12);
        Borrowing returned = buildBorrowing(
                13L, "rahul@student.com", today.minusDays(15), today.minusDays(1), today, BorrowingStatus.RETURNED
        );
        when(borrowingRepository.findDueSoonBorrowings(today, today.plusDays(5))).thenReturn(List.of());
        when(borrowingRepository.findDueTodayBorrowings(today)).thenReturn(List.of());
        when(borrowingRepository.findOverdueBorrowings(today)).thenReturn(List.of(returned));

        NotificationRunResponse response = createService("smtp.gmail.com").processDueAndOverdueNotifications(today);

        assertEquals(0, response.overdueNoticesSent());
        assertEquals(1, response.skippedCount());
        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void stopsRemindersWhenReturnIsRequested() {
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);
        LocalDate today = LocalDate.of(2026, 12, 12);
        Borrowing returnRequested = buildBorrowing(
                18L, "rahul@student.com", today.minusDays(15), today.minusDays(1), null, BorrowingStatus.RETURN_REQUESTED
        );
        returnRequested.setReturnRequestDate(today);
        when(borrowingRepository.findDueSoonBorrowings(today, today.plusDays(5))).thenReturn(List.of());
        when(borrowingRepository.findDueTodayBorrowings(today)).thenReturn(List.of());
        when(borrowingRepository.findOverdueBorrowings(today)).thenReturn(List.of(returnRequested));

        NotificationRunResponse response = createService("smtp.gmail.com").processDueAndOverdueNotifications(today);

        assertEquals(0, response.overdueNoticesSent());
        assertEquals(1, response.skippedCount());
        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void handlesMissingOrInvalidEmailSafelyByLoggingSkippedOutcome() {
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);
        LocalDate today = LocalDate.of(2026, 12, 12);
        Borrowing invalidEmailBorrowing = buildBorrowing(
                14L, "invalid-email-address", today.minusDays(15), today.minusDays(1), null, BorrowingStatus.ISSUED
        );
        when(borrowingRepository.findDueSoonBorrowings(today, today.plusDays(5))).thenReturn(List.of());
        when(borrowingRepository.findDueTodayBorrowings(today)).thenReturn(List.of());
        when(borrowingRepository.findOverdueBorrowings(today)).thenReturn(List.of(invalidEmailBorrowing));
        when(notificationLogRepository.existsByBorrowingIdAndNotificationTypeAndNotificationDateAndDeliveryStatus(
                14L, NotificationType.OVERDUE_NOTICE, today, NotificationDeliveryStatus.SENT))
                .thenReturn(false);

        NotificationRunResponse response = createService("smtp.gmail.com").processDueAndOverdueNotifications(today);

        assertEquals(0, response.overdueNoticesSent());
        assertEquals(1, response.skippedCount());
        verify(javaMailSender, never()).send(any(SimpleMailMessage.class));

        ArgumentCaptor<NotificationLog> logCaptor = ArgumentCaptor.forClass(NotificationLog.class);
        verify(notificationLogRepository).save(logCaptor.capture());
        assertEquals(NotificationDeliveryStatus.SKIPPED, logCaptor.getValue().getDeliveryStatus());
    }

    @Test
    void logsFailedDeliveryAndAllowsRetryOnSameDate() {
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);
        LocalDate today = LocalDate.of(2026, 12, 12);
        Borrowing overdue = buildBorrowing(
                15L, "rahul@student.com", today.minusDays(16), today.minusDays(2), null, BorrowingStatus.ISSUED
        );
        when(borrowingRepository.findDueSoonBorrowings(today, today.plusDays(5))).thenReturn(List.of());
        when(borrowingRepository.findDueTodayBorrowings(today)).thenReturn(List.of());
        when(borrowingRepository.findOverdueBorrowings(today)).thenReturn(List.of(overdue));
        when(notificationLogRepository.existsByBorrowingIdAndNotificationTypeAndNotificationDateAndDeliveryStatus(
                15L, NotificationType.OVERDUE_NOTICE, today, NotificationDeliveryStatus.SENT))
                .thenReturn(false)
                .thenReturn(false);

        doThrow(new MailSendException("SMTP timeout"))
                .doNothing()
                .when(javaMailSender).send(any(SimpleMailMessage.class));

        NotificationService service = createService("smtp.gmail.com");

        NotificationRunResponse failedRun = service.processDueAndOverdueNotifications(today);
        assertEquals(0, failedRun.overdueNoticesSent());
        assertEquals(1, failedRun.skippedCount());

        NotificationRunResponse retryRun = service.processDueAndOverdueNotifications(today);
        assertEquals(1, retryRun.overdueNoticesSent());
        assertEquals(0, retryRun.skippedCount());

        ArgumentCaptor<NotificationLog> logCaptor = ArgumentCaptor.forClass(NotificationLog.class);
        verify(notificationLogRepository, times(2)).save(logCaptor.capture());
        List<NotificationLog> savedLogs = logCaptor.getAllValues();
        assertEquals(NotificationDeliveryStatus.FAILED, savedLogs.get(0).getDeliveryStatus());
        assertEquals("SMTP timeout", savedLogs.get(0).getErrorMessage());
        assertEquals(NotificationDeliveryStatus.SENT, savedLogs.get(1).getDeliveryStatus());
    }

    @Test
    void usesAsiaKolkataTimezoneByDefaultInServiceAndScheduler() throws NoSuchMethodException {
        NotificationService defaultService = createService("smtp.gmail.com");
        assertEquals(ZoneId.of("Asia/Kolkata"), defaultService.getNotificationZone());

        Method scheduledMethod = NotificationScheduler.class.getMethod("sendScheduledNotifications");
        Scheduled scheduled = scheduledMethod.getAnnotation(Scheduled.class);
        assertEquals("${app.notifications.cron:0 0 9 * * *}", scheduled.cron());
        assertEquals("${app.notifications.timezone:Asia/Kolkata}", scheduled.zone());
    }

    private Borrowing buildBorrowing(
            Long id,
            String studentEmail,
            LocalDate issueDate,
            LocalDate dueDate,
            LocalDate returnDate,
            BorrowingStatus status
    ) {
        Book book = new Book("Clean Code", "Robert C. Martin", "978-0132350884", "Prentice Hall", "Software", 5, 4);
        book.setId(30L);
        User student = new User("Rahul Sharma", studentEmail, "$2a$10$hash", UserRole.STUDENT);
        student.setId(2L);
        User librarian = new User("Lib User", "lib@library.org", "$2a$10$hash", UserRole.LIBRARIAN);
        librarian.setId(10L);

        Borrowing borrowing = new Borrowing(book, student, librarian, issueDate, dueDate, status);
        borrowing.setId(id);
        borrowing.setReturnDate(returnDate);
        return borrowing;
    }
}
