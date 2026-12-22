package com.blinkut.catalog.entity;

import java.io.Serializable;
import java.util.Objects;

public class ProductViewId implements Serializable {
  private String storeId;
  private String productId;

  public ProductViewId() {}

  public ProductViewId(String storeId, String productId) {
    this.storeId = storeId;
    this.productId = productId;
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof ProductViewId that)) {
      return false;
    }
    return Objects.equals(storeId, that.storeId) && Objects.equals(productId, that.productId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(storeId, productId);
  }
}
