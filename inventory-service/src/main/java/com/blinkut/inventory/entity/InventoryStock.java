package com.blinkut.inventory.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

@Entity
@Table(name = "inventory")
@IdClass(InventoryStockId.class)
public class InventoryStock {
  @Id
  @Column(name = "store_id")
  private String storeId;

  @Id
  @Column(name = "product_id")
  private String productId;

  @Column(nullable = false)
  private int available;

  @Column(nullable = false)
  private int reserved;

  @Column(name = "confirmed_qty", nullable = false)
  private int confirmedQty;

  @Column(name = "seed_stock", nullable = false)
  private int seedStock;

  @Column(nullable = false)
  private long version;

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

  public int getAvailable() {
    return available;
  }

  public void setAvailable(int available) {
    this.available = available;
  }

  public int getReserved() {
    return reserved;
  }

  public void setReserved(int reserved) {
    this.reserved = reserved;
  }

  public int getConfirmedQty() {
    return confirmedQty;
  }

  public void setConfirmedQty(int confirmedQty) {
    this.confirmedQty = confirmedQty;
  }

  public int getSeedStock() {
    return seedStock;
  }

  public void setSeedStock(int seedStock) {
    this.seedStock = seedStock;
  }

  public long getVersion() {
    return version;
  }

  public void setVersion(long version) {
    this.version = version;
  }
}
