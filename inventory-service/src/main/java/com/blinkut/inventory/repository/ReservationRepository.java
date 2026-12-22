package com.blinkut.inventory.repository;

import com.blinkut.inventory.entity.Reservation;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationRepository extends JpaRepository<Reservation, String> {

  void deleteByStoreIdAndProductId(String storeId, String productId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select r from Reservation r where r.id = :id")
  Optional<Reservation> lockById(@Param("id") String id);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      update Reservation r
      set r.status = :status, r.updatedAt = :updatedAt
      where r.id = :id and r.status = 'RESERVED'
      """)
  int markIfReserved(
      @Param("id") String id, @Param("status") String status, @Param("updatedAt") LocalDateTime updatedAt);

  List<Reservation> findTop50ByStatusAndExpiresAtBeforeOrderByExpiresAtAsc(String status, LocalDateTime now);
}
