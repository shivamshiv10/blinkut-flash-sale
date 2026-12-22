package com.blinkut.checkout.service.impl;

import com.blinkut.checkout.client.InventoryClient;
import com.blinkut.checkout.client.PaymentClient;
import com.blinkut.checkout.config.BlinkutProperties;
import com.blinkut.checkout.config.SignatureUtil;
import com.blinkut.checkout.dto.CheckoutRequest;
import com.blinkut.checkout.dto.OrderResponse;
import com.blinkut.checkout.dto.PaymentCreateResponse;
import com.blinkut.checkout.dto.ReservationView;
import com.blinkut.checkout.dto.WebhookRequest;
import com.blinkut.checkout.entity.IdempotencyRecord;
import com.blinkut.checkout.entity.OrderEntity;
import com.blinkut.checkout.entity.OutboxEvent;
import com.blinkut.checkout.entity.ProcessedWebhook;
import com.blinkut.checkout.exception.ApiException;
import com.blinkut.checkout.repository.IdempotencyRepository;
import com.blinkut.checkout.repository.OrderRepository;
import com.blinkut.checkout.repository.OutboxRepository;
import com.blinkut.checkout.repository.ProcessedWebhookRepository;
import com.blinkut.checkout.service.CheckoutService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CheckoutServiceImpl implements CheckoutService {
  private final OrderRepository orderRepository;
  private final IdempotencyRepository idempotencyRepository;
  private final ProcessedWebhookRepository webhookRepository;
  private final OutboxRepository outboxRepository;
  private final InventoryClient inventoryClient;
  private final PaymentClient paymentClient;
  private final BlinkutProperties properties;
  private final ObjectMapper mapper;

  public CheckoutServiceImpl(
      OrderRepository orderRepository,
      IdempotencyRepository idempotencyRepository,
      ProcessedWebhookRepository webhookRepository,
      OutboxRepository outboxRepository,
      InventoryClient inventoryClient,
      PaymentClient paymentClient,
      BlinkutProperties properties,
      ObjectMapper mapper) {
    this.orderRepository = orderRepository;
    this.idempotencyRepository = idempotencyRepository;
    this.webhookRepository = webhookRepository;
    this.outboxRepository = outboxRepository;
    this.inventoryClient = inventoryClient;
    this.paymentClient = paymentClient;
    this.properties = properties;
    this.mapper = mapper;
  }

  @Override
  public OrderResponse checkout(
      String userId, String idempotencyKey, CheckoutRequest request, String paymentOutcome, String correlationId) {
    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      throw new ApiException(400, "BAD_REQUEST", "Idempotency-Key is required");
    }
    if (request.getReservationId() == null || request.getReservationId().isBlank()) {
      throw new ApiException(400, "BAD_REQUEST", "reservation_id is required");
    }
    String hash = sha256(request.getReservationId());
    OrderResponse replay = replayIfPresent(idempotencyKey, hash);
    if (replay != null) {
      return replay;
    }

    IdempotencyRecord record = new IdempotencyRecord();
    record.setIdemKey(idempotencyKey);
    record.setRequestHash(hash);
    record.setHttpStatus(0);
    record.setResponseBody("");
    record.setCreatedAt(LocalDateTime.now());
    try {
      idempotencyRepository.saveAndFlush(record);
    } catch (DataIntegrityViolationException ex) {
      OrderResponse existing = waitForReplay(idempotencyKey, hash);
      if (existing != null) {
        return existing;
      }
      throw new ApiException(409, "IDEMPOTENCY_IN_PROGRESS", "Same checkout is still running");
    }

    try {
      ReservationView reservation = inventoryClient.get(request.getReservationId());
      if (!userId.equals(reservation.getUserId()) || !"RESERVED".equals(reservation.getStatus())) {
        throw new ApiException(409, "RESERVATION_INVALID", "Reservation is not active for this user");
      }

      OrderEntity order = new OrderEntity();
      order.setId(UUID.randomUUID().toString());
      order.setReservationId(reservation.getReservationId());
      order.setStoreId(reservation.getStoreId());
      order.setProductId(reservation.getProductId());
      order.setUserId(userId);
      order.setQty(reservation.getQty());
      order.setStatus("PENDING_PAYMENT");
      order.setIdempotencyKey(idempotencyKey);
      order.setCreatedAt(LocalDateTime.now());
      order.setUpdatedAt(LocalDateTime.now());
      orderRepository.save(order);
      writeOutbox("order.pending", order);

      String outcome = resolveOutcome(paymentOutcome);
      PaymentCreateResponse payment =
          paymentClient.create(order.getId(), order.getReservationId(), outcome, correlationId);
      order.setPaymentId(payment.getPaymentId());
      order.setUpdatedAt(LocalDateTime.now());
      orderRepository.save(order);

      OrderResponse response = toResponse(order);
      record.setHttpStatus(200);
      record.setResponseBody(mapper.writeValueAsString(response));
      idempotencyRepository.save(record);
      return response;
    } catch (ApiException ex) {
      record.setHttpStatus(ex.getStatus());
      record.setResponseBody("{\"error\":\"" + ex.getCode() + "\",\"message\":\"" + ex.getMessage() + "\"}");
      idempotencyRepository.save(record);
      throw ex;
    } catch (Exception ex) {
      record.setHttpStatus(500);
      record.setResponseBody("{\"error\":\"CHECKOUT_FAILED\",\"message\":\"Checkout failed\"}");
      idempotencyRepository.save(record);
      throw new ApiException(500, "CHECKOUT_FAILED", "Checkout failed");
    }
  }

  @Override
  public OrderResponse getOrder(String orderId) {
    OrderEntity order =
        orderRepository.findById(orderId).orElseThrow(() -> new ApiException(404, "NOT_FOUND", "Order not found"));
    return toResponse(order);
  }

  @Override
  @Transactional
  public void handleWebhook(byte[] rawBody, String signature) {
    if (!SignatureUtil.matches(
        properties.getWebhookSecret(), signature, rawBody, properties.getWebhookToleranceSeconds())) {
      throw new ApiException(401, "INVALID_SIGNATURE", "Webhook signature is invalid");
    }
    WebhookRequest webhook;
    try {
      webhook = mapper.readValue(rawBody, WebhookRequest.class);
    } catch (Exception ex) {
      throw new ApiException(400, "BAD_REQUEST", "Webhook body is invalid");
    }
    if (webhook.getEventId() == null || webhook.getOrderId() == null) {
      throw new ApiException(400, "BAD_REQUEST", "event_id and order_id are required");
    }
    if (webhookRepository.existsById(webhook.getEventId())) {
      return;
    }
    OrderEntity order =
        orderRepository
            .findById(webhook.getOrderId())
            .orElseThrow(() -> new ApiException(404, "NOT_FOUND", "Order not found"));

    ProcessedWebhook processed = new ProcessedWebhook();
    processed.setEventId(webhook.getEventId());
    processed.setOrderId(order.getId());
    processed.setCreatedAt(LocalDateTime.now());
    try {
      webhookRepository.saveAndFlush(processed);
    } catch (DataIntegrityViolationException ex) {
      return;
    }

    if (!"PENDING_PAYMENT".equals(order.getStatus())) {
      return;
    }
    if ("SUCCEEDED".equals(webhook.getStatus())) {
      try {
        inventoryClient.confirm(order.getReservationId());
      } catch (ApiException ex) {
        if (ex.getStatus() == 409) {
          return;
        }
        throw ex;
      }
      if (orderRepository.updateIfPending(order.getId(), "CONFIRMED", LocalDateTime.now()) == 1) {
        order.setStatus("CONFIRMED");
        writeOutbox("order.confirmed", order);
      }
    } else if ("FAILED".equals(webhook.getStatus())) {
      try {
        inventoryClient.release(order.getReservationId(), "PAYMENT_FAILED");
      } catch (ApiException ex) {
        if (ex.getStatus() != 409) {
          throw ex;
        }
      }
      if (orderRepository.updateIfPending(order.getId(), "FAILED", LocalDateTime.now()) == 1) {
        order.setStatus("FAILED");
        writeOutbox("order.failed", order);
      }
    } else {
      throw new ApiException(400, "BAD_REQUEST", "Unknown payment status");
    }
  }

  @Override
  @Transactional
  public int cancelTimedOut() {
    LocalDateTime cutoff = LocalDateTime.now().minusSeconds(properties.getPaymentTimeoutSeconds());
    int count = 0;
    for (OrderEntity order : orderRepository.findByStatusAndCreatedAtBefore("PENDING_PAYMENT", cutoff)) {
      if (orderRepository.updateIfPending(order.getId(), "CANCELLED", LocalDateTime.now()) == 1) {
        try {
          inventoryClient.release(order.getReservationId(), "PAYMENT_TIMEOUT");
        } catch (ApiException ex) {
          if (ex.getStatus() != 409) {
            throw ex;
          }
        }
        order.setStatus("CANCELLED");
        writeOutbox("order.cancelled", order);
        count++;
      }
    }
    return count;
  }

  private String resolveOutcome(String header) {
    if (properties.isEvalEnabled() && header != null && !header.isBlank()) {
      String value = header.trim().toUpperCase();
      if (value.equals("SUCCESS") || value.equals("FAIL") || value.equals("TIMEOUT")) {
        return value;
      }
    }
    return "SUCCESS";
  }

  private OrderResponse replayIfPresent(String key, String hash) {
    return idempotencyRepository
        .findById(key)
        .map(record -> readReplay(record, hash))
        .orElse(null);
  }

  private OrderResponse waitForReplay(String key, String hash) {
    for (int i = 0; i < 20; i++) {
      OrderResponse response = replayIfPresent(key, hash);
      if (response != null) {
        return response;
      }
      try {
        Thread.sleep(100);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        break;
      }
    }
    return null;
  }

  private OrderResponse readReplay(IdempotencyRecord record, String hash) {
    if (!hash.equals(record.getRequestHash())) {
      throw new ApiException(409, "IDEMPOTENCY_CONFLICT", "Idempotency-Key was used with a different body");
    }
    if (record.getHttpStatus() == 0) {
      return null;
    }
    if (record.getHttpStatus() != 200) {
      throw new ApiException(record.getHttpStatus(), "IDEMPOTENT_REPLAY", "Previous checkout failed");
    }
    try {
      return mapper.readValue(record.getResponseBody(), OrderResponse.class);
    } catch (Exception ex) {
      throw new ApiException(500, "CHECKOUT_FAILED", "Could not read previous checkout");
    }
  }

  private void writeOutbox(String eventType, OrderEntity order) {
    String eventId = UUID.randomUUID().toString();
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("order_id", order.getId());
    payload.put("reservation_id", order.getReservationId());
    payload.put("store_id", order.getStoreId());
    payload.put("product_id", order.getProductId());
    payload.put("user_id", order.getUserId());
    payload.put("qty", order.getQty());
    payload.put("status", order.getStatus());
    Map<String, Object> event = new LinkedHashMap<>();
    event.put("event_id", eventId);
    event.put("event_type", eventType);
    event.put("occurred_at", Instant.now().toString());
    event.put("aggregate_id", order.getStoreId() + ":" + order.getProductId());
    event.put("sequence_no", Instant.now().toEpochMilli());
    event.put("payload", payload);
    try {
      OutboxEvent outbox = new OutboxEvent();
      outbox.setEventId(eventId);
      outbox.setEventType(eventType);
      outbox.setAggregateId(order.getStoreId() + ":" + order.getProductId());
      outbox.setSequenceNo(Instant.now().toEpochMilli());
      outbox.setPayload(mapper.writeValueAsString(event));
      outbox.setStatus("PENDING");
      outbox.setCreatedAt(LocalDateTime.now());
      outboxRepository.save(outbox);
    } catch (Exception ex) {
      throw new IllegalStateException("Could not write order event", ex);
    }
  }

  private OrderResponse toResponse(OrderEntity order) {
    OrderResponse response = new OrderResponse();
    response.setId(order.getId());
    response.setStatus(order.getStatus());
    response.setReservationId(order.getReservationId());
    response.setStoreId(order.getStoreId());
    response.setProductId(order.getProductId());
    response.setQty(order.getQty());
    return response;
  }

  private String sha256(String value) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (Exception ex) {
      throw new IllegalStateException("Could not hash request", ex);
    }
  }
}
