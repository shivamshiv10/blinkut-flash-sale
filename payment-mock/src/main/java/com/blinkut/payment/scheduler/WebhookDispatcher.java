package com.blinkut.payment.scheduler;

import com.blinkut.payment.service.PaymentService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class WebhookDispatcher {
  private final PaymentService paymentService;

  public WebhookDispatcher(PaymentService paymentService) {
    this.paymentService = paymentService;
  }

  @Scheduled(fixedDelay = 200)
  public void dispatch() {
    paymentService.dispatchDue();
  }
}
