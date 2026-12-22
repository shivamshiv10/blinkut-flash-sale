package com.blinkut.inventory.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public class SetupRequest {
  @JsonProperty("store_id")
  private String storeId;

  @JsonProperty("product_id")
  private String productId;

  private int stock;
  private int users;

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

  public int getStock() {
    return stock;
  }

  public void setStock(int stock) {
    this.stock = stock;
  }

  public int getUsers() {
    return users;
  }

  public void setUsers(int users) {
    this.users = users;
  }
}
