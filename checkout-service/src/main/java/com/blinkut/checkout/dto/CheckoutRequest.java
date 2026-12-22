package com.blinkut.checkout.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public class CheckoutRequest {
  @JsonProperty("reservation_id")
  private String reservationId;

  public String getReservationId() { return reservationId; }
  public void setReservationId(String reservationId) { this.reservationId = reservationId; }
}
