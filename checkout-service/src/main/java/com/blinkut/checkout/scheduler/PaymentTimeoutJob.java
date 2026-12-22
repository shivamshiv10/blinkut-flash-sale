package com.blinkut.checkout.scheduler;

import com.blinkut.checkout.service.CheckoutService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentTimeoutJob {
  private final CheckoutService checkoutService;

  public PaymentTimeoutJob(CheckoutService checkoutService) {
    this.checkoutService = checkoutService;
  }

  @Scheduled(fixedDelay = 1000)
  public void cancel() {
    checkoutService.cancelTimedOut();
  }
}
