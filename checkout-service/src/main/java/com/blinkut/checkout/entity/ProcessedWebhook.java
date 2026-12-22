package com.blinkut.checkout.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "processed_webhooks")
public class ProcessedWebhook {
  @Id
  @Column(name = "event_id")
  private String eventId;

  @Column(name = "order_id", nullable = false)
  private String orderId;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  public String getEventId() { return eventId; }
  public void setEventId(String eventId) { this.eventId = eventId; }
  public String getOrderId() { return orderId; }
  public void setOrderId(String orderId) { this.orderId = orderId; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
