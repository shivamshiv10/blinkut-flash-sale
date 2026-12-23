package com.blinkut.inventory.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public class EvalConfigRequest {
  @JsonProperty("reserve_max_inflight")
  private Integer reserveMaxInflight;

  public Integer getReserveMaxInflight() {
    return reserveMaxInflight;
  }

  public void setReserveMaxInflight(Integer reserveMaxInflight) {
    this.reserveMaxInflight = reserveMaxInflight;
  }
}
