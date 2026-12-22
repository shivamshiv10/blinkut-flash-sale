package com.blinkut.checkout.controller;

import com.blinkut.checkout.dto.CheckoutRequest;
import com.blinkut.checkout.dto.OrderResponse;
import com.blinkut.checkout.service.CheckoutService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class CheckoutController {
  private final CheckoutService checkoutService;

  public CheckoutController(CheckoutService checkoutService) {
    this.checkoutService = checkoutService;
  }

  @PostMapping("/checkout")
  public OrderResponse checkout(
      @RequestBody CheckoutRequest request,
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
      @RequestHeader(value = "X-Payment-Outcome", required = false) String paymentOutcome,
      @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
      HttpServletRequest httpRequest) {
    String userId = (String) httpRequest.getAttribute("userId");
    return checkoutService.checkout(userId, idempotencyKey, request, paymentOutcome, correlationId);
  }

  @GetMapping("/orders/{id}")
  public OrderResponse get(@PathVariable String id) {
    return checkoutService.getOrder(id);
  }
}
