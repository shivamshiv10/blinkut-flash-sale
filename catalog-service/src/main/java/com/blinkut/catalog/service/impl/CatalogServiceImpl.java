package com.blinkut.catalog.service.impl;

import com.blinkut.catalog.dto.ProductResponse;
import com.blinkut.catalog.dto.StoreProductsResponse;
import com.blinkut.catalog.entity.ProcessedEvent;
import com.blinkut.catalog.entity.ProductView;
import com.blinkut.catalog.entity.ProductViewId;
import com.blinkut.catalog.repository.ProcessedEventRepository;
import com.blinkut.catalog.repository.ProductViewRepository;
import com.blinkut.catalog.service.CatalogService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CatalogServiceImpl implements CatalogService {
  private final ProductViewRepository productViewRepository;
  private final ProcessedEventRepository processedEventRepository;
  private final StringRedisTemplate redis;
  private final ObjectMapper mapper;

  public CatalogServiceImpl(
      ProductViewRepository productViewRepository,
      ProcessedEventRepository processedEventRepository,
      StringRedisTemplate redis,
      ObjectMapper mapper) {
    this.productViewRepository = productViewRepository;
    this.processedEventRepository = processedEventRepository;
    this.redis = redis;
    this.mapper = mapper;
  }

  @Override
  public StoreProductsResponse products(String storeId) {
    String cacheKey = "catalog:" + storeId;
    String cached = redis.opsForValue().get(cacheKey);
    if (cached != null) {
      try {
        return mapper.readValue(cached, StoreProductsResponse.class);
      } catch (Exception ignored) {
        redis.delete(cacheKey);
      }
    }
    List<ProductResponse> products = new ArrayList<>();
    for (ProductView view : productViewRepository.findByStoreId(storeId)) {
      ProductResponse product = new ProductResponse();
      product.setProductId(view.getProductId());
      product.setName(view.getName());
      product.setAvailable(view.getAvailable());
      product.setReserved(view.getReserved());
      product.setConfirmedQty(view.getConfirmedQty());
      product.setUpdatedAt(view.getUpdatedAt());
      products.add(product);
    }
    StoreProductsResponse response = new StoreProductsResponse(storeId, products);
    try {
      redis.opsForValue().set(cacheKey, mapper.writeValueAsString(response), Duration.ofSeconds(15));
    } catch (Exception ignored) {
      // Cache miss on the next read is acceptable.
    }
    return response;
  }

  @Override
  @Transactional
  public void applyEvent(String json) {
    try {
      JsonNode event = mapper.readTree(json);
      String type = event.path("event_type").asText();
      if (!type.startsWith("inventory.")) {
        return;
      }
      String eventId = event.path("event_id").asText();
      if (processedEventRepository.existsById(eventId)) {
        return;
      }
      JsonNode payload = event.path("payload");
      String storeId = payload.path("store_id").asText();
      String productId = payload.path("product_id").asText();
      long sequence = event.path("sequence_no").asLong();
      ProductView view =
          productViewRepository.findById(new ProductViewId(storeId, productId)).orElseGet(ProductView::new);
      if (view.getStoreId() != null && sequence <= view.getSequenceNo()) {
        markProcessed(eventId);
        return;
      }
      view.setStoreId(storeId);
      view.setProductId(productId);
      view.setName("Flash " + productId);
      view.setAvailable(payload.path("available").asInt());
      view.setReserved(payload.path("reserved").asInt());
      view.setConfirmedQty(payload.path("confirmed_qty").asInt());
      view.setSequenceNo(sequence);
      view.setUpdatedAt(LocalDateTime.now());
      productViewRepository.save(view);
      markProcessed(eventId);
      redis.delete("catalog:" + storeId);
    } catch (Exception ex) {
      throw new IllegalStateException("Could not apply catalog event", ex);
    }
  }

  @Override
  @Transactional
  public void replay() {
    productViewRepository.deleteAll();
    processedEventRepository.deleteAll();
    List<MapRecord<String, Object, Object>> records =
        redis.opsForStream().range("blinkut.events", Range.unbounded());
    if (records == null) {
      return;
    }
    for (MapRecord<String, Object, Object> record : records) {
      Object data = record.getValue().get("data");
      if (data != null) {
        applyEvent(String.valueOf(data));
      }
    }
  }

  private void markProcessed(String eventId) {
    ProcessedEvent processed = new ProcessedEvent();
    processed.setEventId(eventId);
    processed.setConsumedAt(LocalDateTime.now());
    processedEventRepository.save(processed);
  }
}
