package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.NotificationRunResponse;
import com.smartlibrary.backend.entity.Borrowing;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.entity.FinePaymentStatus;
import com.smartlibrary.backend.entity.NotificationDeliveryStatus;
import com.smartlibrary.backend.entity.NotificationLog;
import com.smartlibrary.backend.entity.NotificationType;
import com.smartlibrary.backend.repository.BorrowingRepository;
import com.smartlibrary.backend.repository.NotificationLogRepository;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Dispatches borrowing confirmations, return confirmations, and daily due/overdue reminders via Spring Boot Mail.
 */
@Service
public class NotificationService {

    public static final String DEFAULT_TIMEZONE = "Asia/Kolkata";

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final int MAX_ERROR_MESSAGE_LENGTH = 500;

    private final BorrowingRepository borrowingRepository;
    private final NotificationLogRepository notificationLogRepository;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final String mailHost;
    private final String fromAddress;
    private final int dueSoonDays;
    private final BigDecimal dailyFineRate;
    private final ZoneId notificationZone;

    public NotificationService(
            BorrowingRepository borrowingRepository,
            NotificationLogRepository notificationLogRepository,
            ObjectProvider<JavaMailSender> mailSenderProvider,
            String mailHost,
            String fromAddress,
            int dueSoonDays,
            BigDecimal dailyFineRate
    ) {
        this(
                borrowingRepository,
                notificationLogRepository,
                mailSenderProvider,
                mailHost,
                fromAddress,
                dueSoonDays,
                dailyFineRate,
                DEFAULT_TIMEZONE
        );
    }

    @Autowired
    public NotificationService(
            BorrowingRepository borrowingRepository,
            NotificationLogRepository notificationLogRepository,
            ObjectProvider<JavaMailSender> mailSenderProvider,
            @Value("${spring.mail.host:}") String mailHost,
            @Value("${app.notifications.from-address:no-reply@smartlibrary.local}") String fromAddress,
            @Value("${app.notifications.due-soon-days:5}") int dueSoonDays,
            @Value("${app.fines.daily-rate:5.00}") BigDecimal dailyFineRate,
            @Value("${app.notifications.timezone:Asia/Kolkata}") String notificationTimezone
    ) {
        this.borrowingRepository = borrowingRepository;
        this.notificationLogRepository = notificationLogRepository;
        this.mailSenderProvider = mailSenderProvider;
        this.mailHost = mailHost;
        this.fromAddress = fromAddress;
        this.dueSoonDays = Math.max(dueSoonDays, 0);
        this.dailyFineRate = FineCalculator.normalizeDailyRate(dailyFineRate);
        this.notificationZone = resolveZone(notificationTimezone);
    }

    public ZoneId getNotificationZone() {
        return notificationZone;
    }

    public boolean isSmtpConfigured() {
        return mailHost != null
                && !mailHost.trim().isEmpty()
                && mailSenderProvider.getIfAvailable() != null;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean sendBorrowingConfirmation(Long borrowingId) {
        Borrowing borrowing = borrowingRepository.findWithDetailsById(borrowingId).orElse(null);
        if (borrowing == null) {
            log.warn("Borrowing confirmation skipped: borrowing ID {} was not found.", borrowingId);
            return false;
        }
        return sendTransactionalNotification(borrowing, NotificationType.BORROWING_CONFIRMATION, currentNotificationDate());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean sendReturnConfirmation(Long borrowingId) {
        Borrowing borrowing = borrowingRepository.findWithDetailsById(borrowingId).orElse(null);
        if (borrowing == null) {
            log.warn("Return confirmation skipped: borrowing ID {} was not found.", borrowingId);
            return false;
        }
        return sendTransactionalNotification(borrowing, NotificationType.RETURN_CONFIRMATION, currentNotificationDate());
    }

    @Transactional
    public NotificationRunResponse processDueAndOverdueNotifications() {
        return processDueAndOverdueNotifications(currentNotificationDate());
    }

    private LocalDate currentNotificationDate() {
        return LocalDate.now(notificationZone);
    }

    private static ZoneId resolveZone(String timezone) {
        if (timezone == null || timezone.trim().isEmpty()) {
            return ZoneId.of(DEFAULT_TIMEZONE);
        }
        return ZoneId.of(timezone.trim());
    }

    NotificationRunResponse processDueAndOverdueNotifications(LocalDate today) {
        if (!isSmtpConfigured()) {
            log.info("SMTP is not configured; skipping due-date and overdue email notifications.");
            return new NotificationRunResponse(false, 0, 0, 0);
        }

        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        int dueRemindersSent = 0;
        int overdueSent = 0;
        int skipped = 0;

        List<Borrowing> dueSoonBorrowings =
                borrowingRepository.findDueSoonBorrowings(today, today.plusDays(dueSoonDays));
        for (Borrowing borrowing : dueSoonBorrowings) {
            if (dispatchNotification(mailSender, borrowing, NotificationType.DUE_SOON_REMINDER, today)) {
                dueRemindersSent++;
            } else {
                skipped++;
            }
        }

        List<Borrowing> dueTodayBorrowings = borrowingRepository.findDueTodayBorrowings(today);
        for (Borrowing borrowing : dueTodayBorrowings) {
            if (dispatchNotification(mailSender, borrowing, NotificationType.DUE_DATE_REMINDER, today)) {
                dueRemindersSent++;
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

        return new NotificationRunResponse(true, dueRemindersSent, overdueSent, skipped);
    }

    private boolean sendTransactionalNotification(
            Borrowing borrowing,
            NotificationType type,
            LocalDate today
    ) {
        if (!isSmtpConfigured()) {
            log.info("SMTP is not configured; skipping {} email for borrowing ID {}.", type, borrowing.getId());
            recordOutcome(
                    borrowing,
                    safeRecipientLabel(borrowing),
                    type,
                    today,
                    NotificationDeliveryStatus.SKIPPED,
                    "SMTP is not configured"
            );
            return false;
        }
        return dispatchNotification(mailSenderProvider.getIfAvailable(), borrowing, type, today);
    }

    private boolean dispatchNotification(
            JavaMailSender mailSender,
            Borrowing borrowing,
            NotificationType type,
            LocalDate today
    ) {
        if (type != NotificationType.RETURN_CONFIRMATION
                && (borrowing.getReturnDate() != null
                || borrowing.getStatus() == BorrowingStatus.RETURNED
                || borrowing.getStatus() == BorrowingStatus.RETURN_REQUESTED)) {
            return false;
        }

        if (notificationLogRepository.existsByBorrowingIdAndNotificationTypeAndNotificationDateAndDeliveryStatus(
                borrowing.getId(), type, today, NotificationDeliveryStatus.SENT)) {
            return false;
        }

        String recipient = borrowing.getStudent() != null ? borrowing.getStudent().getEmail() : null;
        if (!isValidEmail(recipient)) {
            log.warn("Skipping {} email for borrowing ID {}: missing or invalid student email.", type, borrowing.getId());
            recordOutcome(
                    borrowing,
                    safeRecipientLabel(borrowing),
                    type,
                    today,
                    NotificationDeliveryStatus.SKIPPED,
                    "Missing or invalid student email address"
            );
            return false;
        }

        SimpleMailMessage message = buildEmailMessage(borrowing, recipient.trim(), type, today);
        try {
            mailSender.send(message);
            recordOutcome(borrowing, recipient.trim(), type, today, NotificationDeliveryStatus.SENT, null);
            log.info("Sent {} email notification for borrowing ID {} on {}.", type, borrowing.getId(), today);
            return true;
        } catch (MailException ex) {
            log.error(
                    "Unable to send {} email notification for borrowing ID {}. Reason: {}",
                    type,
                    borrowing.getId(),
                    ex.getMessage(),
                    ex
            );
            recordOutcome(
                    borrowing,
                    recipient.trim(),
                    type,
                    today,
                    NotificationDeliveryStatus.FAILED,
                    truncate(ex.getMessage())
            );
            return false;
        }
    }

    private void recordOutcome(
            Borrowing borrowing,
            String recipientEmail,
            NotificationType type,
            LocalDate date,
            NotificationDeliveryStatus status,
            String errorMessage
    ) {
        notificationLogRepository.save(new NotificationLog(
                borrowing,
                recipientEmail,
                type,
                date,
                status,
                errorMessage,
                Instant.now()
        ));
    }

    private boolean isValidEmail(String email) {
        if (email == null || email.trim().isEmpty()) {
            return false;
        }
        try {
            InternetAddress address = new InternetAddress(email.trim(), true);
            address.validate();
            return email.trim().contains("@");
        } catch (AddressException ex) {
            return false;
        }
    }

    private String safeRecipientLabel(Borrowing borrowing) {
        String email = borrowing.getStudent() != null ? borrowing.getStudent().getEmail() : null;
        if (email == null || email.trim().isEmpty()) {
            return "MISSING_EMAIL";
        }
        String trimmed = email.trim();
        return trimmed.length() > 255 ? trimmed.substring(0, 255) : trimmed;
    }

    private String truncate(String value) {
        if (value == null) {
            return "Mail delivery failed";
        }
        return value.length() > MAX_ERROR_MESSAGE_LENGTH
                ? value.substring(0, MAX_ERROR_MESSAGE_LENGTH)
                : value;
    }

    private SimpleMailMessage buildEmailMessage(
            Borrowing borrowing,
            String recipientEmail,
            NotificationType type,
            LocalDate today
    ) {
        SimpleMailMessage message = new SimpleMailMessage();
        if (fromAddress != null && !fromAddress.trim().isEmpty()) {
            message.setFrom(fromAddress.trim());
        }
        message.setTo(recipientEmail);

        String studentName = borrowing.getStudent().getFullName();
        String bookTitle = borrowing.getBook().getTitle();
        BigDecimal formattedRate = dailyFineRate.setScale(2, RoundingMode.HALF_UP);

        switch (type) {
            case BORROWING_CONFIRMATION -> {
                message.setSubject("Library Borrowing Confirmation: " + bookTitle);
                message.setText(String.format(
                        "Hello %s,%n%nYour book borrowing has been confirmed.%n"
                                + "Book: \"%s\"%n"
                                + "Borrowing Date: %s%n"
                                + "Due Date: %s%n%n"
                                + "Please return the book on or before the due date to avoid overdue fines (₹%s/day).%n%n"
                                + "Smart Library Management System",
                        studentName,
                        bookTitle,
                        borrowing.getIssueDate(),
                        borrowing.getDueDate(),
                        formattedRate
                ));
            }
            case RETURN_CONFIRMATION -> {
                BigDecimal fineAmount = borrowing.getFineAmount() != null
                        ? borrowing.getFineAmount().setScale(2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                String fineSummary = fineAmount.compareTo(BigDecimal.ZERO) > 0
                        ? String.format("Fine Assessed: ₹%s (Payment Status: %s).",
                                fineAmount,
                                borrowing.getFinePaymentStatus() != null
                                        ? borrowing.getFinePaymentStatus()
                                        : FinePaymentStatus.UNPAID)
                        : "Fine Assessed: ₹0.00 (Returned on time — no fine charged).";

                message.setSubject("Library Return Confirmation: " + bookTitle);
                message.setText(String.format(
                        "Hello %s,%n%nYour book return has been confirmed.%n"
                                + "Book: \"%s\"%n"
                                + "Actual Return Date: %s%n"
                                + "%s%n%n"
                                + "Thank you for using the Smart Library Management System.",
                        studentName,
                        bookTitle,
                        borrowing.getReturnDate(),
                        fineSummary
                ));
            }
            case DUE_SOON_REMINDER -> {
                long daysRemaining = Math.max(ChronoUnit.DAYS.between(today, borrowing.getDueDate()), 0L);
                message.setSubject("Library Reminder: Book Due in " + daysRemaining + " Day(s) - " + bookTitle);
                message.setText(String.format(
                        "Hello %s,%n%nThis is a reminder that your borrowed book \"%s\" is due on %s (%d day(s) remaining).%n"
                                + "Please return it on or before the due date to avoid overdue fines (₹%s/day).%n%n"
                                + "Smart Library Management System",
                        studentName,
                        bookTitle,
                        borrowing.getDueDate(),
                        daysRemaining,
                        formattedRate
                ));
            }
            case DUE_DATE_REMINDER -> {
                message.setSubject("Library Reminder: Book Due Today - " + bookTitle);
                message.setText(String.format(
                        "Hello %s,%n%nYour borrowed book \"%s\" is due today (%s).%n"
                                + "Please return it today to avoid overdue fines (₹%s/day starting tomorrow).%n%n"
                                + "Smart Library Management System",
                        studentName,
                        bookTitle,
                        borrowing.getDueDate(),
                        formattedRate
                ));
            }
            case OVERDUE_NOTICE -> {
                long overdueDays = FineCalculator.calculateOverdueDays(borrowing.getDueDate(), today);
                BigDecimal currentFine = dailyFineRate.multiply(BigDecimal.valueOf(overdueDays))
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
                        currentFine,
                        formattedRate
                ));
            }
        }
        return message;
    }
}
