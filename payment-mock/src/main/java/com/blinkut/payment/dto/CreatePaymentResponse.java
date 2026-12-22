package com.blinkut.payment.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public class CreatePaymentResponse {
  @JsonProperty("payment_id")
  private String paymentId;

  private String status;

  public CreatePaymentResponse() {}

  public CreatePaymentResponse(String paymentId, String status) {
    this.paymentId = paymentId;
    this.status = status;
  }

  public String getPaymentId() { return paymentId; }
  public void setPaymentId(String paymentId) { this.paymentId = paymentId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
