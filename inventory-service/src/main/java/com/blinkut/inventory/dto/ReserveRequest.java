package com.blinkut.inventory.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public class ReserveRequest {
  @JsonProperty("store_id")
  private String storeId;

  @JsonProperty("product_id")
  private String productId;

  private int qty;

  public String getStoreId() {
    return storeId;
  }

  public void setStoreId(String storeId) {
    this.storeId = storeId;
  }

  public String getProductId() {
    return productId;
  }

  public void setProductId(String productId) {
    this.productId = productId;
  }

  public int getQty() {
    return qty;
  }

  public void setQty(int qty) {
    this.qty = qty;
  }
}
