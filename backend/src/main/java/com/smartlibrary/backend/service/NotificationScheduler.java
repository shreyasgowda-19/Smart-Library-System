package com.smartlibrary.backend.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled job that periodically dispatches due-date and overdue email notifications.
 */
@Component
public class NotificationScheduler {

    private final NotificationService notificationService;

    public NotificationScheduler(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Scheduled(
            cron = "${app.notifications.cron:0 0 9 * * *}",
            zone = "${app.notifications.timezone:Asia/Kolkata}"
    )
    public void sendScheduledNotifications() {
        notificationService.processDueAndOverdueNotifications();
    }
}
