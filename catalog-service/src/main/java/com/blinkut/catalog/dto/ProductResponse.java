package com.blinkut.catalog.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;

public class ProductResponse {
  @JsonProperty("product_id")
  private String productId;

  private String name;
  private int available;
  private int reserved;

  @JsonProperty("confirmed_qty")
  private int confirmedQty;

  @JsonProperty("updated_at")
  private LocalDateTime updatedAt;

  public String getProductId() { return productId; }
  public void setProductId(String productId) { this.productId = productId; }
  public String getName() { return name; }
  public void setName(String name) { this.name = name; }
  public int getAvailable() { return available; }
  public void setAvailable(int available) { this.available = available; }
  public int getReserved() { return reserved; }
  public void setReserved(int reserved) { this.reserved = reserved; }
  public int getConfirmedQty() { return confirmedQty; }
  public void setConfirmedQty(int confirmedQty) { this.confirmedQty = confirmedQty; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
