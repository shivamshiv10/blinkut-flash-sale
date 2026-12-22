package com.blinkut.catalog.consumer;

import com.blinkut.catalog.service.CatalogService;
import java.time.Duration;
import java.util.List;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CatalogEventConsumer {
  private final StringRedisTemplate redis;
  private final CatalogService catalogService;

  public CatalogEventConsumer(StringRedisTemplate redis, CatalogService catalogService) {
    this.redis = redis;
    this.catalogService = catalogService;
  }

  @Scheduled(fixedDelay = 400)
  public void poll() {
    ensureGroup();
    List<MapRecord<String, Object, Object>> records =
        redis.opsForStream()
            .read(
                Consumer.from("catalog", "catalog-1"),
                StreamReadOptions.empty().count(20).block(Duration.ofMillis(200)),
                StreamOffset.create("blinkut.events", ReadOffset.lastConsumed()));
    if (records == null) {
      return;
    }
    for (MapRecord<String, Object, Object> record : records) {
      Object data = record.getValue().get("data");
      if (data != null) {
        catalogService.applyEvent(String.valueOf(data));
      }
      redis.opsForStream().acknowledge("blinkut.events", "catalog", record.getId());
    }
  }

  private void ensureGroup() {
    try {
      redis.opsForStream().createGroup("blinkut.events", ReadOffset.from("0"), "catalog");
    } catch (Exception ignored) {
      // Group already exists, or the stream has not been created yet.
    }
  }
}
