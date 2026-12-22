package com.blinkut.checkout.client;

import com.blinkut.checkout.config.BlinkutProperties;
import com.blinkut.checkout.dto.ReservationView;
import com.blinkut.checkout.exception.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class InventoryClient {
  private final RestClient restClient;
  private final String internalKey;

  public InventoryClient(BlinkutProperties properties) {
    this.restClient = RestClient.builder().baseUrl(properties.getInventoryBaseUrl()).build();
    this.internalKey = properties.getInternalApiKey();
  }

  public ReservationView get(String reservationId) {
    return restClient
        .get()
        .uri("/internal/reservations/{id}", reservationId)
        .header("X-Internal-Key", internalKey)
        .retrieve()
        .onStatus(HttpStatusCode::isError, (req, res) -> {
          throw new ApiException(res.getStatusCode().value(), "RESERVATION_INVALID", "Reservation cannot be checked out");
        })
        .body(ReservationView.class);
  }

  public void confirm(String reservationId) {
    post("/internal/reservations/{id}/confirm", reservationId, Map.of());
  }

  public void release(String reservationId, String reason) {
    post("/internal/reservations/{id}/release", reservationId, Map.of("reason", reason));
  }

  private void post(String path, String reservationId, Map<String, String> body) {
    restClient
        .post()
        .uri(path, reservationId)
        .header("X-Internal-Key", internalKey)
        .body(body)
        .retrieve()
        .onStatus(status -> status.value() == 409, (req, res) -> {
          throw new ApiException(409, "RESERVATION_NOT_ACTIVE", "Reservation is no longer active");
        })
        .onStatus(HttpStatusCode::isError, (req, res) -> {
          throw new ApiException(502, "INVENTORY_ERROR", "Inventory call failed");
        })
        .toBodilessEntity();
  }
}
