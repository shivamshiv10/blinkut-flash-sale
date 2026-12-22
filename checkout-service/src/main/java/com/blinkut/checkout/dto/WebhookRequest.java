package com.blinkut.checkout.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public class WebhookRequest {
  @JsonProperty("event_id")
  private String eventId;

  @JsonProperty("payment_id")
  private String paymentId;

  @JsonProperty("order_id")
  private String orderId;

  @JsonProperty("reservation_id")
  private String reservationId;

  private String status;

  public String getEventId() { return eventId; }
  public void setEventId(String eventId) { this.eventId = eventId; }
  public String getPaymentId() { return paymentId; }
  public void setPaymentId(String paymentId) { this.paymentId = paymentId; }
  public String getOrderId() { return orderId; }
  public void setOrderId(String orderId) { this.orderId = orderId; }
  public String getReservationId() { return reservationId; }
  public void setReservationId(String reservationId) { this.reservationId = reservationId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
