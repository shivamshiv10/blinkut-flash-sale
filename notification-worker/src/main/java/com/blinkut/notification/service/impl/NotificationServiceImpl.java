package com.blinkut.notification.service.impl;

import com.blinkut.notification.entity.NotificationRecord;
import com.blinkut.notification.repository.NotificationRepository;
import com.blinkut.notification.service.NotificationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationServiceImpl implements NotificationService {
  private final NotificationRepository notificationRepository;
  private final ObjectMapper mapper;

  public NotificationServiceImpl(NotificationRepository notificationRepository, ObjectMapper mapper) {
    this.notificationRepository = notificationRepository;
    this.mapper = mapper;
  }

  @Override
  @Transactional
  public void applyEvent(String json) {
    try {
      JsonNode event = mapper.readTree(json);
      String type = event.path("event_type").asText();
      if (!type.startsWith("order.")) {
        return;
      }
      String eventId = event.path("event_id").asText();
      if (notificationRepository.existsByEventId(eventId)) {
        return;
      }
      JsonNode payload = event.path("payload");
      NotificationRecord record = new NotificationRecord();
      record.setId(UUID.randomUUID().toString());
      record.setEventId(eventId);
      record.setOrderId(payload.path("order_id").asText());
      record.setUserId(payload.path("user_id").asText());
      record.setType(type);
      record.setMessage("Order " + payload.path("order_id").asText() + " " + payload.path("status").asText());
      record.setCreatedAt(LocalDateTime.now());
      notificationRepository.save(record);
    } catch (Exception ex) {
      throw new IllegalStateException("Could not apply notification event", ex);
    }
  }
}
