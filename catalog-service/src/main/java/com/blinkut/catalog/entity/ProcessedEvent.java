package com.blinkut.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "processed_events")
public class ProcessedEvent {
  @Id
  @Column(name = "event_id")
  private String eventId;

  @Column(name = "consumed_at", nullable = false)
  private LocalDateTime consumedAt;

  public String getEventId() { return eventId; }
  public void setEventId(String eventId) { this.eventId = eventId; }
  public LocalDateTime getConsumedAt() { return consumedAt; }
  public void setConsumedAt(LocalDateTime consumedAt) { this.consumedAt = consumedAt; }
}
