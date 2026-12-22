package com.blinkut.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "payments")
public class Payment {
  @Id
  private String id;

  @Column(name = "order_id", nullable = false)
  private String orderId;

  @Column(name = "reservation_id", nullable = false)
  private String reservationId;

  @Column(nullable = false)
  private String outcome;

  @Column(nullable = false)
  private String status;

  @Column(name = "correlation_id")
  private String correlationId;

  @Column(name = "webhook_due_at", nullable = false)
  private LocalDateTime webhookDueAt;

  @Column(name = "webhook_sent_at")
  private LocalDateTime webhookSentAt;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  public String getId() { return id; }
  public void setId(String id) { this.id = id; }
  public String getOrderId() { return orderId; }
  public void setOrderId(String orderId) { this.orderId = orderId; }
  public String getReservationId() { return reservationId; }
  public void setReservationId(String reservationId) { this.reservationId = reservationId; }
  public String getOutcome() { return outcome; }
  public void setOutcome(String outcome) { this.outcome = outcome; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public String getCorrelationId() { return correlationId; }
  public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }
  public LocalDateTime getWebhookDueAt() { return webhookDueAt; }
  public void setWebhookDueAt(LocalDateTime webhookDueAt) { this.webhookDueAt = webhookDueAt; }
  public LocalDateTime getWebhookSentAt() { return webhookSentAt; }
  public void setWebhookSentAt(LocalDateTime webhookSentAt) { this.webhookSentAt = webhookSentAt; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
