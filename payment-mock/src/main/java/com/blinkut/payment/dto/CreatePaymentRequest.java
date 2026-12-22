package com.blinkut.payment.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public class CreatePaymentRequest {
  @JsonProperty("order_id")
  private String orderId;

  @JsonProperty("reservation_id")
  private String reservationId;

  private String outcome;

  @JsonProperty("correlation_id")
  private String correlationId;

  public String getOrderId() { return orderId; }
  public void setOrderId(String orderId) { this.orderId = orderId; }
  public String getReservationId() { return reservationId; }
  public void setReservationId(String reservationId) { this.reservationId = reservationId; }
  public String getOutcome() { return outcome; }
  public void setOutcome(String outcome) { this.outcome = outcome; }
  public String getCorrelationId() { return correlationId; }
  public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }
}
