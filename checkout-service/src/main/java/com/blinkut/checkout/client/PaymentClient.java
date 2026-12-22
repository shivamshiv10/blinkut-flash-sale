package com.blinkut.checkout.client;

import com.blinkut.checkout.config.BlinkutProperties;
import com.blinkut.checkout.dto.PaymentCreateResponse;
import com.blinkut.checkout.exception.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class PaymentClient {
  private final RestClient restClient;
  private final String internalKey;

  public PaymentClient(BlinkutProperties properties) {
    this.restClient = RestClient.builder().baseUrl(properties.getPaymentBaseUrl()).build();
    this.internalKey = properties.getInternalApiKey();
  }

  public PaymentCreateResponse create(String orderId, String reservationId, String outcome, String correlationId) {
    return restClient
        .post()
        .uri("/internal/payments")
        .header("X-Internal-Key", internalKey)
        .body(
            Map.of(
                "order_id", orderId,
                "reservation_id", reservationId,
                "outcome", outcome,
                "correlation_id", correlationId == null ? "" : correlationId))
        .retrieve()
        .onStatus(HttpStatusCode::isError, (req, res) -> {
          throw new ApiException(502, "PAYMENT_ERROR", "Payment provider failed");
        })
        .body(PaymentCreateResponse.class);
  }
}
