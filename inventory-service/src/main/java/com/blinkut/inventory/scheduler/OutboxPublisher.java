package com.blinkut.inventory.scheduler;

import com.blinkut.inventory.entity.OutboxEvent;
import com.blinkut.inventory.repository.OutboxRepository;
import java.time.LocalDateTime;
import java.util.Map;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OutboxPublisher {
  private final OutboxRepository outboxRepository;
  private final StringRedisTemplate redis;

  public OutboxPublisher(OutboxRepository outboxRepository, StringRedisTemplate redis) {
    this.outboxRepository = outboxRepository;
    this.redis = redis;
  }

  @Scheduled(fixedDelay = 500)
  @Transactional
  public void publish() {
    for (OutboxEvent event : outboxRepository.findTop50ByStatusOrderByIdAsc("PENDING")) {
      redis.opsForStream().add(StreamRecords.string(Map.of("data", event.getPayload())).withStreamKey("blinkut.events"));
      event.setStatus("PUBLISHED");
      event.setPublishedAt(LocalDateTime.now());
      outboxRepository.save(event);
    }
  }
}
