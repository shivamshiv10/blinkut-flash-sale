package com.blinkut.catalog.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public class StoreProductsResponse {
  @JsonProperty("store_id")
  private String storeId;

  private List<ProductResponse> products;

  public StoreProductsResponse() {}

  public StoreProductsResponse(String storeId, List<ProductResponse> products) {
    this.storeId = storeId;
    this.products = products;
  }

  public String getStoreId() { return storeId; }
  public void setStoreId(String storeId) { this.storeId = storeId; }
  public List<ProductResponse> getProducts() { return products; }
  public void setProducts(List<ProductResponse> products) { this.products = products; }
}
