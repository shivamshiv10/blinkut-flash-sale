package com.blinkut.inventory.service;

import com.blinkut.inventory.config.BlinkutProperties;
import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public class WaitingRoom {
  private static final String MAX_INFLIGHT_KEY = "config:reserve_max_inflight";

  private final StringRedisTemplate redis;
  private final BlinkutProperties properties;

  public WaitingRoom(StringRedisTemplate redis, BlinkutProperties properties) {
    this.redis = redis;
    this.properties = properties;
  }

  public int currentMaxInflight() {
    String override = redis.opsForValue().get(MAX_INFLIGHT_KEY);
    if (override == null || override.isBlank()) {
      return properties.getReserveMaxInflight();
    }
    try {
      return Integer.parseInt(override);
    } catch (NumberFormatException ex) {
      return properties.getReserveMaxInflight();
    }
  }

  public void setMaxInflight(int value) {
    redis.opsForValue().set(MAX_INFLIGHT_KEY, String.valueOf(value));
  }

  public boolean tryEnter(String storeId, String productId) {
    String key = inflightKey(storeId, productId);
    Long count = redis.opsForValue().increment(key);
    redis.expire(key, Duration.ofSeconds(10));
    if (count != null && count > currentMaxInflight()) {
      redis.opsForValue().decrement(key);
      return false;
    }
    return true;
  }

  public void leave(String storeId, String productId) {
    String key = inflightKey(storeId, productId);
    Long count = redis.opsForValue().decrement(key);
    if (count != null && count <= 0) {
      redis.delete(key);
    }
  }

  public long enqueue(String storeId, String productId, String userId) {
    String key = waitKey(storeId, productId);
    Long index = redis.opsForList().indexOf(key, userId);
    if (index == null) {
      redis.opsForList().rightPush(key, userId);
      redis.expire(key, Duration.ofMinutes(2));
      Long size = redis.opsForList().size(key);
      return size == null ? 1 : size;
    }
    return index + 1;
  }

  public void dequeue(String storeId, String productId, String userId) {
    redis.opsForList().remove(waitKey(storeId, productId), 0, userId);
  }

  private String inflightKey(String storeId, String productId) {
    return "inflight:" + storeId + ":" + productId;
  }

  private String waitKey(String storeId, String productId) {
    return "wait:" + storeId + ":" + productId;
  }
}
