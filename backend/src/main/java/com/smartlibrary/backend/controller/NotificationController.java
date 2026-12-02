package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.dto.NotificationRunResponse;
import com.smartlibrary.backend.service.NotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller allowing administrators to trigger due-date and overdue email notifications on demand.
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @PostMapping("/trigger")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<NotificationRunResponse> triggerNotifications() {
        return ResponseEntity.ok(notificationService.processDueAndOverdueNotifications());
    }
}
