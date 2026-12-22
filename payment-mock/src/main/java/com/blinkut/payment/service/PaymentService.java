package com.blinkut.payment.service;

import com.blinkut.payment.dto.CreatePaymentRequest;
import com.blinkut.payment.dto.CreatePaymentResponse;

public interface PaymentService {
  CreatePaymentResponse create(CreatePaymentRequest request);

  void dispatchDue();
}
