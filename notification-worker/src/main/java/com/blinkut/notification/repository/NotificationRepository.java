package com.blinkut.notification.repository;

import com.blinkut.notification.entity.NotificationRecord;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<NotificationRecord, String> {
  boolean existsByEventId(String eventId);
}
