package com.blinkut.inventory.entity;

import java.io.Serializable;
import java.util.Objects;

public class InventoryStockId implements Serializable {
  private String storeId;
  private String productId;

  public InventoryStockId() {}

  public InventoryStockId(String storeId, String productId) {
    this.storeId = storeId;
    this.productId = productId;
  }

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

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof InventoryStockId that)) {
      return false;
    }
    return Objects.equals(storeId, that.storeId) && Objects.equals(productId, that.productId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(storeId, productId);
  }
}
