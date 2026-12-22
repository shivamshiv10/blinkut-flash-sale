package com.blinkut.inventory.repository;

import com.blinkut.inventory.entity.InventoryStock;
import com.blinkut.inventory.entity.InventoryStockId;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InventoryStockRepository extends JpaRepository<InventoryStock, InventoryStockId> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select s from InventoryStock s where s.storeId = :storeId and s.productId = :productId")
  Optional<InventoryStock> lockByStoreAndProduct(
      @Param("storeId") String storeId, @Param("productId") String productId);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          UPDATE inventory
          SET available = available - :qty,
              reserved = reserved + :qty,
              version = version + 1
          WHERE store_id = :storeId AND product_id = :productId AND available >= :qty
          """,
      nativeQuery = true)
  int reserveStock(
      @Param("storeId") String storeId, @Param("productId") String productId, @Param("qty") int qty);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          UPDATE inventory
          SET reserved = reserved - :qty,
              confirmed_qty = confirmed_qty + :qty,
              version = version + 1
          WHERE store_id = :storeId AND product_id = :productId AND reserved >= :qty
          """,
      nativeQuery = true)
  int confirmStock(
      @Param("storeId") String storeId, @Param("productId") String productId, @Param("qty") int qty);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          UPDATE inventory
          SET available = available + :qty,
              reserved = reserved - :qty,
              version = version + 1
          WHERE store_id = :storeId AND product_id = :productId AND reserved >= :qty
          """,
      nativeQuery = true)
  int releaseStock(
      @Param("storeId") String storeId, @Param("productId") String productId, @Param("qty") int qty);
}
