package com.blinkut.checkout.controller;

import com.blinkut.checkout.service.CheckoutService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
public class WebhookController {
  private final CheckoutService checkoutService;

  public WebhookController(CheckoutService checkoutService) {
    this.checkoutService = checkoutService;
  }

  @PostMapping("/webhook")
  public Map<String, String> webhook(
      HttpServletRequest request, @RequestHeader(value = "X-Signature", required = false) String signature)
      throws IOException {
    checkoutService.handleWebhook(request.getInputStream().readAllBytes(), signature);
    return Map.of("status", "ok");
  }
}
