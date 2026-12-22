package com.blinkut.checkout.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public class PaymentCreateResponse {
  @JsonProperty("payment_id")
  private String paymentId;

  private String status;

  public String getPaymentId() { return paymentId; }
  public void setPaymentId(String paymentId) { this.paymentId = paymentId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
