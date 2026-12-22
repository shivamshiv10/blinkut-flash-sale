package com.blinkut.payment.controller;

import com.blinkut.payment.dto.CreatePaymentRequest;
import com.blinkut.payment.dto.CreatePaymentResponse;
import com.blinkut.payment.service.PaymentService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/payments")
public class PaymentController {
  private final PaymentService paymentService;

  public PaymentController(PaymentService paymentService) {
    this.paymentService = paymentService;
  }

  @PostMapping
  public CreatePaymentResponse create(@RequestBody CreatePaymentRequest request) {
    return paymentService.create(request);
  }
}
