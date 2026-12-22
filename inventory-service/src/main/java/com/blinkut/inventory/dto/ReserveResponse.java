package com.blinkut.inventory.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public class ReserveResponse {
  @JsonProperty("reservation_id")
  private String reservationId;

  public ReserveResponse() {}

  public ReserveResponse(String reservationId) {
    this.reservationId = reservationId;
  }

  public String getReservationId() {
    return reservationId;
  }

  public void setReservationId(String reservationId) {
    this.reservationId = reservationId;
  }
}
