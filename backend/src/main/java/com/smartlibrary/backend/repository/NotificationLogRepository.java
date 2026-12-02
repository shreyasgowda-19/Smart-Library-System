package com.smartlibrary.backend.repository;

import com.smartlibrary.backend.entity.NotificationLog;
import com.smartlibrary.backend.entity.NotificationType;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for {@link NotificationLog} entities.
 */
public interface NotificationLogRepository extends JpaRepository<NotificationLog, Long> {

    boolean existsByBorrowingIdAndNotificationType(Long borrowingId, NotificationType notificationType);
}
