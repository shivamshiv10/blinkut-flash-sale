package com.blinkut.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "product_view")
@IdClass(ProductViewId.class)
public class ProductView {
  @Id
  @Column(name = "store_id")
  private String storeId;

  @Id
  @Column(name = "product_id")
  private String productId;

  @Column(nullable = false)
  private String name;

  @Column(nullable = false)
  private int available;

  @Column(nullable = false)
  private int reserved;

  @Column(name = "confirmed_qty", nullable = false)
  private int confirmedQty;

  @Column(name = "sequence_no", nullable = false)
  private long sequenceNo;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  public String getStoreId() { return storeId; }
  public void setStoreId(String storeId) { this.storeId = storeId; }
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
  public long getSequenceNo() { return sequenceNo; }
  public void setSequenceNo(long sequenceNo) { this.sequenceNo = sequenceNo; }
  public LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
