package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.NotificationRunResponse;
import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.NotificationLog;
import com.smartlibrary.backend.entity.NotificationType;
import com.smartlibrary.backend.repository.BorrowingRepository;
import com.smartlibrary.backend.repository.NotificationLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Dispatches due-date reminders and overdue notices using Spring Boot Mail without exposing credentials.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final BorrowingRepository borrowingRepository;
    private final NotificationLogRepository notificationLogRepository;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final String mailHost;
    private final String fromAddress;
    private final int dueSoonDays;
    private final BigDecimal dailyFineRate;

    public NotificationService(
            BorrowingRepository borrowingRepository,
            NotificationLogRepository notificationLogRepository,
            ObjectProvider<JavaMailSender> mailSenderProvider,
            @Value("${spring.mail.host:}") String mailHost,
            @Value("${app.notifications.from-address:no-reply@smartlibrary.local}") String fromAddress,
            @Value("${app.notifications.due-soon-days:2}") int dueSoonDays,
            @Value("${app.fines.daily-rate:5.00}") BigDecimal dailyFineRate
    ) {
        this.borrowingRepository = borrowingRepository;
        this.notificationLogRepository = notificationLogRepository;
        this.mailSenderProvider = mailSenderProvider;
        this.mailHost = mailHost;
        this.fromAddress = fromAddress;
        this.dueSoonDays = Math.max(dueSoonDays, 0);
        this.dailyFineRate = FineCalculator.normalizeDailyRate(dailyFineRate);
    }

    public boolean isSmtpConfigured() {
        return mailHost != null
                && !mailHost.trim().isEmpty()
                && mailSenderProvider.getIfAvailable() != null;
    }

    @Transactional
    public NotificationRunResponse processDueAndOverdueNotifications() {
        if (!isSmtpConfigured()) {
            log.info("SMTP is not configured; skipping due-date and overdue email notifications.");
            return new NotificationRunResponse(false, 0, 0, 0);
        }

        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        LocalDate today = LocalDate.now();
        int dueSoonSent = 0;
        int overdueSent = 0;
        int skipped = 0;

        List<Borrowing> dueSoonBorrowings = borrowingRepository.findDueSoonBorrowings(today, today.plusDays(dueSoonDays));
        for (Borrowing borrowing : dueSoonBorrowings) {
            if (dispatchNotification(mailSender, borrowing, NotificationType.DUE_SOON_REMINDER, today)) {
                dueSoonSent++;
            } else {
                skipped++;
            }
        }

        List<Borrowing> overdueBorrowings = borrowingRepository.findOverdueBorrowings(today);
        for (Borrowing borrowing : overdueBorrowings) {
            if (dispatchNotification(mailSender, borrowing, NotificationType.OVERDUE_NOTICE, today)) {
                overdueSent++;
            } else {
                skipped++;
            }
        }

        return new NotificationRunResponse(true, dueSoonSent, overdueSent, skipped);
    }

    private boolean dispatchNotification(
            JavaMailSender mailSender,
            Borrowing borrowing,
            NotificationType type,
            LocalDate today
    ) {
        if (notificationLogRepository.existsByBorrowingIdAndNotificationType(borrowing.getId(), type)) {
            return false;
        }

        String recipient = borrowing.getStudent().getEmail();
        if (recipient == null || recipient.trim().isEmpty()) {
            return false;
        }

        SimpleMailMessage message = buildEmailMessage(borrowing, type, today);
        try {
            mailSender.send(message);
            notificationLogRepository.save(new NotificationLog(borrowing, recipient, type, Instant.now()));
            return true;
        } catch (MailException ex) {
            log.error(
                "Unable to send {} email notification for borrowing ID {}. Reason: {}",
                type,
                borrowing.getId(),
                ex.getMessage(),
                ex
            );
            return false;
        }
    }

    private SimpleMailMessage buildEmailMessage(Borrowing borrowing, NotificationType type, LocalDate today) {
        SimpleMailMessage message = new SimpleMailMessage();
        if (fromAddress != null && !fromAddress.trim().isEmpty()) {
            message.setFrom(fromAddress.trim());
        }
        message.setTo(borrowing.getStudent().getEmail());

        String studentName = borrowing.getStudent().getFullName();
        String bookTitle = borrowing.getBook().getTitle();
        if (type == NotificationType.DUE_SOON_REMINDER) {
            message.setSubject("Library Reminder: Book Due Soon - " + bookTitle);
            message.setText(String.format(
                    "Hello %s,%n%nThis is a reminder that your borrowed book \"%s\" is due on %s.%n"
                            + "Please return it on or before the due date to avoid overdue fines (₹%s/day).%n%n"
                            + "Smart Library Management System",
                    studentName,
                    bookTitle,
                    borrowing.getDueDate(),
                    dailyFineRate.setScale(2, RoundingMode.HALF_UP)
            ));
        } else {
            long overdueDays = FineCalculator.calculateOverdueDays(borrowing.getDueDate(), today);
            BigDecimal estimatedFine = dailyFineRate.multiply(BigDecimal.valueOf(overdueDays))
                    .setScale(2, RoundingMode.HALF_UP);
            message.setSubject("Library Overdue Notice: " + bookTitle);
            message.setText(String.format(
                    "Hello %s,%n%nYour borrowed book \"%s\" was due on %s and is now %d day(s) overdue.%n"
                            + "Current accrued fine: ₹%s (₹%s/day). Please return the book as soon as possible.%n%n"
                            + "Smart Library Management System",
                    studentName,
                    bookTitle,
                    borrowing.getDueDate(),
                    overdueDays,
                    estimatedFine,
                    dailyFineRate.setScale(2, RoundingMode.HALF_UP)
            ));
        }
        return message;
    }
}
