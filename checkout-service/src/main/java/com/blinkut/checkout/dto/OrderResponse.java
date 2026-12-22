package com.blinkut.checkout.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public class OrderResponse {
  private String id;
  private String status;

  @JsonProperty("reservation_id")
  private String reservationId;

  @JsonProperty("store_id")
  private String storeId;

  @JsonProperty("product_id")
  private String productId;

  private int qty;

  public String getId() { return id; }
  public void setId(String id) { this.id = id; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public String getReservationId() { return reservationId; }
  public void setReservationId(String reservationId) { this.reservationId = reservationId; }
  public String getStoreId() { return storeId; }
  public void setStoreId(String storeId) { this.storeId = storeId; }
  public String getProductId() { return productId; }
  public void setProductId(String productId) { this.productId = productId; }
  public int getQty() { return qty; }
  public void setQty(int qty) { this.qty = qty; }
}
