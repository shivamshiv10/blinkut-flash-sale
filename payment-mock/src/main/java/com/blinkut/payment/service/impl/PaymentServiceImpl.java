package com.blinkut.payment.service.impl;

import com.blinkut.payment.config.BlinkutProperties;
import com.blinkut.payment.config.SignatureUtil;
import com.blinkut.payment.dto.CreatePaymentRequest;
import com.blinkut.payment.dto.CreatePaymentResponse;
import com.blinkut.payment.entity.Payment;
import com.blinkut.payment.repository.PaymentRepository;
import com.blinkut.payment.service.PaymentService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

@Service
public class PaymentServiceImpl implements PaymentService {
  private final PaymentRepository paymentRepository;
  private final BlinkutProperties properties;
  private final ObjectMapper mapper;
  private final RestClient restClient = RestClient.create();

  public PaymentServiceImpl(PaymentRepository paymentRepository, BlinkutProperties properties, ObjectMapper mapper) {
    this.paymentRepository = paymentRepository;
    this.properties = properties;
    this.mapper = mapper;
  }

  @Override
  @Transactional
  public CreatePaymentResponse create(CreatePaymentRequest request) {
    return paymentRepository
        .findByOrderId(request.getOrderId())
        .map(existing -> new CreatePaymentResponse(existing.getId(), existing.getStatus()))
        .orElseGet(() -> insert(request));
  }

  private CreatePaymentResponse insert(CreatePaymentRequest request) {
    String outcome = request.getOutcome();
    if (outcome == null || outcome.isBlank()) {
      outcome = ThreadLocalRandom.current().nextDouble() < properties.getFailRate() ? "FAIL" : "SUCCESS";
    }
    Payment payment = new Payment();
    payment.setId(UUID.randomUUID().toString());
    payment.setOrderId(request.getOrderId());
    payment.setReservationId(request.getReservationId());
    payment.setOutcome(outcome.toUpperCase());
    payment.setStatus("PENDING");
    payment.setCorrelationId(request.getCorrelationId());
    payment.setWebhookDueAt(LocalDateTime.now().plusNanos(properties.getDelayMs() * 1_000_000L));
    payment.setCreatedAt(LocalDateTime.now());
    paymentRepository.save(payment);
    return new CreatePaymentResponse(payment.getId(), "PENDING");
  }

  @Override
  @Transactional
  public void dispatchDue() {
    for (Payment payment : paymentRepository.findByStatusAndWebhookDueAtBefore("PENDING", LocalDateTime.now())) {
      if ("TIMEOUT".equals(payment.getOutcome())) {
        payment.setStatus("TIMED_OUT");
        paymentRepository.save(payment);
        continue;
      }
      String status = "FAIL".equals(payment.getOutcome()) ? "FAILED" : "SUCCEEDED";
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("event_id", UUID.randomUUID().toString());
      body.put("payment_id", payment.getId());
      body.put("order_id", payment.getOrderId());
      body.put("reservation_id", payment.getReservationId());
      body.put("status", status);
      try {
        byte[] raw = mapper.writeValueAsBytes(body);
        long t = System.currentTimeMillis() / 1000;
        String signature = "t=" + t + ",v1=" + SignatureUtil.sign(properties.getWebhookSecret(), t, raw);
        restClient
            .post()
            .uri(properties.getWebhookUrl())
            .contentType(MediaType.APPLICATION_JSON)
            .header("X-Signature", signature)
            .body(raw)
            .retrieve()
            .toBodilessEntity();
        payment.setStatus("WEBHOOK_SENT");
        payment.setWebhookSentAt(LocalDateTime.now());
        paymentRepository.save(payment);
      } catch (Exception ex) {
        // Leave PENDING so the next tick retries.
      }
    }
  }
}
