package com.blinkut.checkout.service;

import com.blinkut.checkout.dto.CheckoutRequest;
import com.blinkut.checkout.dto.OrderResponse;

public interface CheckoutService {
  OrderResponse checkout(String userId, String idempotencyKey, CheckoutRequest request, String paymentOutcome, String correlationId);

  OrderResponse getOrder(String orderId);

  void handleWebhook(byte[] rawBody, String signature);

  int cancelTimedOut();
}
