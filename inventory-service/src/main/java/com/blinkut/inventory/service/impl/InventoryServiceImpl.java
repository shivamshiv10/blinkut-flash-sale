package com.blinkut.inventory.service.impl;

import com.blinkut.inventory.config.BlinkutProperties;
import com.blinkut.inventory.dto.ReservationResponse;
import com.blinkut.inventory.dto.ReserveRequest;
import com.blinkut.inventory.dto.ReserveResponse;
import com.blinkut.inventory.dto.SetupRequest;
import com.blinkut.inventory.dto.SetupResponse;
import com.blinkut.inventory.dto.UserTokenResponse;
import com.blinkut.inventory.entity.InventoryStock;
import com.blinkut.inventory.entity.InventoryStockId;
import com.blinkut.inventory.entity.OutboxEvent;
import com.blinkut.inventory.entity.Reservation;
import com.blinkut.inventory.exception.ApiException;
import com.blinkut.inventory.repository.InventoryStockRepository;
import com.blinkut.inventory.repository.OutboxRepository;
import com.blinkut.inventory.repository.ReservationRepository;
import com.blinkut.inventory.service.InventoryService;
import com.blinkut.inventory.service.WaitingRoom;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InventoryServiceImpl implements InventoryService {
  private final InventoryStockRepository stockRepository;
  private final ReservationRepository reservationRepository;
  private final OutboxRepository outboxRepository;
  private final StringRedisTemplate redis;
  private final ObjectMapper mapper;
  private final BlinkutProperties properties;
  private final WaitingRoom waitingRoom;

  public InventoryServiceImpl(
      InventoryStockRepository stockRepository,
      ReservationRepository reservationRepository,
      OutboxRepository outboxRepository,
      StringRedisTemplate redis,
      ObjectMapper mapper,
      BlinkutProperties properties,
      WaitingRoom waitingRoom) {
    this.stockRepository = stockRepository;
    this.reservationRepository = reservationRepository;
    this.outboxRepository = outboxRepository;
    this.redis = redis;
    this.mapper = mapper;
    this.properties = properties;
    this.waitingRoom = waitingRoom;
  }

  @Override
  @Transactional
  public SetupResponse setup(SetupRequest request) {
    if (request.getStoreId() == null
        || request.getStoreId().isBlank()
        || request.getProductId() == null
        || request.getProductId().isBlank()) {
      throw new ApiException(400, "BAD_REQUEST", "store_id and product_id are required");
    }
    if (request.getStock() < 0 || request.getUsers() < 1) {
      throw new ApiException(400, "BAD_REQUEST", "stock must be >= 0 and users must be >= 1");
    }

    reservationRepository.deleteByStoreIdAndProductId(request.getStoreId(), request.getProductId());
    InventoryStock stock =
        stockRepository
            .findById(new InventoryStockId(request.getStoreId(), request.getProductId()))
            .orElseGet(InventoryStock::new);
    stock.setStoreId(request.getStoreId());
    stock.setProductId(request.getProductId());
    stock.setAvailable(request.getStock());
    stock.setReserved(0);
    stock.setConfirmedQty(0);
    stock.setSeedStock(request.getStock());
    stock.setVersion(stock.getVersion() + 1);
    stockRepository.save(stock);
    writeOutbox("inventory.seeded", stock, stockPayload(stock), null);

    List<UserTokenResponse> users = new ArrayList<>();
    for (int i = 1; i <= request.getUsers(); i++) {
      String userId = "u_" + UUID.randomUUID().toString().substring(0, 8);
      String token = "tok_" + UUID.randomUUID().toString().replace("-", "");
      redis.opsForValue().set("auth:token:" + token, userId);
      users.add(new UserTokenResponse(userId, token));
    }
    return new SetupResponse(users);
  }

  @Override
  @Transactional
  public ReserveResponse reserve(String userId, ReserveRequest request) {
    if (request.getStoreId() == null || request.getProductId() == null || request.getQty() < 1) {
      throw new ApiException(400, "BAD_REQUEST", "store_id, product_id and qty >= 1 are required");
    }
    enforceRateLimit(userId);

    if (!waitingRoom.tryEnter(request.getStoreId(), request.getProductId())) {
      long position = waitingRoom.enqueue(request.getStoreId(), request.getProductId(), userId);
      throw new ApiException(
          429,
          "WAITING_ROOM",
          "Product is busy, wait and retry",
          1,
          true,
          (int) position);
    }

    try {
      int updated = stockRepository.reserveStock(request.getStoreId(), request.getProductId(), request.getQty());
      if (updated == 0) {
        if (!stockRepository.existsById(new InventoryStockId(request.getStoreId(), request.getProductId()))) {
          throw new ApiException(404, "PRODUCT_NOT_FOUND", "Product is not seeded for this store");
        }
        throw new ApiException(409, "SOLD_OUT", "Not enough stock");
      }

      InventoryStock stock = lockStock(request.getStoreId(), request.getProductId());
      LocalDateTime now = LocalDateTime.now();
      Reservation reservation = new Reservation();
      reservation.setId(UUID.randomUUID().toString());
      reservation.setStoreId(request.getStoreId());
      reservation.setProductId(request.getProductId());
      reservation.setUserId(userId);
      reservation.setQty(request.getQty());
      reservation.setStatus("RESERVED");
      reservation.setExpiresAt(now.plusSeconds(properties.getReservationTtlSeconds()));
      reservation.setCreatedAt(now);
      reservation.setUpdatedAt(now);
      reservationRepository.save(reservation);

      Map<String, Object> payload = stockPayload(stock);
      payload.put("reservation_id", reservation.getId());
      payload.put("user_id", userId);
      payload.put("qty", request.getQty());
      payload.put("ttl_seconds", properties.getReservationTtlSeconds());
      writeOutbox("inventory.reserved", stock, payload, reservation.getId());
      waitingRoom.dequeue(request.getStoreId(), request.getProductId(), userId);
      return new ReserveResponse(reservation.getId());
    } finally {
      waitingRoom.leave(request.getStoreId(), request.getProductId());
    }
  }

  @Override
  @Transactional
  public ReservationResponse confirm(String reservationId) {
    return finish(reservationId, "CONFIRMED", "inventory.confirmed", "CONFIRMED");
  }

  @Override
  @Transactional
  public ReservationResponse release(String reservationId, String reason) {
    return finish(reservationId, "RELEASED", "inventory.released", reason == null ? "RELEASED" : reason);
  }

  @Override
  public ReservationResponse getReservation(String reservationId) {
    Reservation reservation =
        reservationRepository
            .findById(reservationId)
            .orElseThrow(() -> new ApiException(404, "NOT_FOUND", "Reservation not found"));
    return toResponse(reservation);
  }

  @Override
  @Transactional
  public int expireDue() {
    int count = 0;
    List<Reservation> due =
        reservationRepository.findTop50ByStatusAndExpiresAtBeforeOrderByExpiresAtAsc(
            "RESERVED", LocalDateTime.now());
    for (Reservation reservation : due) {
      try {
        finish(reservation.getId(), "EXPIRED", "inventory.released", "EXPIRED");
        count++;
      } catch (ApiException ignored) {
        // Confirm or release won the race.
      }
    }
    return count;
  }

  private ReservationResponse finish(String reservationId, String newStatus, String eventType, String reason) {
    Reservation reservation =
        reservationRepository
            .lockById(reservationId)
            .orElseThrow(() -> new ApiException(404, "NOT_FOUND", "Reservation not found"));
    if (!"RESERVED".equals(reservation.getStatus())) {
      throw new ApiException(409, "RESERVATION_NOT_ACTIVE", "Reservation is " + reservation.getStatus());
    }
    if (reservationRepository.markIfReserved(reservationId, newStatus, LocalDateTime.now()) == 0) {
      throw new ApiException(409, "RESERVATION_NOT_ACTIVE", "Reservation is no longer active");
    }

    if ("CONFIRMED".equals(newStatus)) {
      stockRepository.confirmStock(reservation.getStoreId(), reservation.getProductId(), reservation.getQty());
    } else {
      stockRepository.releaseStock(reservation.getStoreId(), reservation.getProductId(), reservation.getQty());
    }

    InventoryStock stock = lockStock(reservation.getStoreId(), reservation.getProductId());
    Map<String, Object> payload = stockPayload(stock);
    payload.put("reservation_id", reservationId);
    payload.put("qty", reservation.getQty());
    payload.put("reason", reason);
    writeOutbox(eventType, stock, payload, reservationId);

    ReservationResponse response = new ReservationResponse();
    response.setReservationId(reservationId);
    response.setStatus(newStatus);
    return response;
  }

  private InventoryStock lockStock(String storeId, String productId) {
    return stockRepository
        .lockByStoreAndProduct(storeId, productId)
        .orElseThrow(() -> new ApiException(404, "PRODUCT_NOT_FOUND", "Product is not seeded for this store"));
  }

  private void enforceRateLimit(String userId) {
    String key = "ratelimit:reserve:" + userId + ":" + Instant.now().getEpochSecond();
    Long count = redis.opsForValue().increment(key);
    if (count != null && count == 1L) {
      redis.expire(key, Duration.ofSeconds(2));
    }
    if (count != null && count > properties.getReserveMaxPerSecond()) {
      throw new ApiException(429, "RATE_LIMITED", "Too many reserve requests", 1);
    }
  }

  private Map<String, Object> stockPayload(InventoryStock stock) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("store_id", stock.getStoreId());
    payload.put("product_id", stock.getProductId());
    payload.put("available", stock.getAvailable());
    payload.put("reserved", stock.getReserved());
    payload.put("confirmed_qty", stock.getConfirmedQty());
    payload.put("seed_stock", stock.getSeedStock());
    payload.put("version", stock.getVersion());
    return payload;
  }

  private void writeOutbox(String eventType, InventoryStock stock, Map<String, Object> payload, String reservationId) {
    String eventId = UUID.randomUUID().toString();
    Map<String, Object> event = new LinkedHashMap<>();
    event.put("event_id", eventId);
    event.put("event_type", eventType);
    event.put("occurred_at", Instant.now().toString());
    event.put("aggregate_id", stock.getStoreId() + ":" + stock.getProductId());
    event.put("sequence_no", stock.getVersion());
    event.put("payload", payload);
    if (reservationId != null) {
      event.put("reservation_id", reservationId);
    }
    String json;
    try {
      json = mapper.writeValueAsString(event);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Could not write event", ex);
    }

    OutboxEvent outbox = new OutboxEvent();
    outbox.setEventId(eventId);
    outbox.setEventType(eventType);
    outbox.setAggregateId(stock.getStoreId() + ":" + stock.getProductId());
    outbox.setSequenceNo(stock.getVersion());
    outbox.setPayload(json);
    outbox.setStatus("PENDING");
    outbox.setCreatedAt(LocalDateTime.now());
    outboxRepository.save(outbox);
  }

  private ReservationResponse toResponse(Reservation reservation) {
    ReservationResponse response = new ReservationResponse();
    response.setId(reservation.getId());
    response.setReservationId(reservation.getId());
    response.setStoreId(reservation.getStoreId());
    response.setProductId(reservation.getProductId());
    response.setUserId(reservation.getUserId());
    response.setQty(reservation.getQty());
    response.setStatus(reservation.getStatus());
    return response;
  }
}
