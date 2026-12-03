package com.smartlibrary.backend.repository;

import com.smartlibrary.backend.entity.NotificationDeliveryStatus;
import com.smartlibrary.backend.entity.NotificationLog;
import com.smartlibrary.backend.entity.NotificationType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;

/**
 * Spring Data JPA repository for {@link NotificationLog} entities.
 */
public interface NotificationLogRepository extends JpaRepository<NotificationLog, Long> {

    boolean existsByBorrowingIdAndNotificationTypeAndNotificationDateAndDeliveryStatus(
            Long borrowingId,
            NotificationType notificationType,
            LocalDate notificationDate,
            NotificationDeliveryStatus deliveryStatus
    );
}
