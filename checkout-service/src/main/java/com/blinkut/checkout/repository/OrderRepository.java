package com.blinkut.checkout.repository;

import com.blinkut.checkout.entity.OrderEntity;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<OrderEntity, String> {
  List<OrderEntity> findByStatusAndCreatedAtBefore(String status, LocalDateTime cutoff);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("update OrderEntity o set o.status = :status, o.updatedAt = :now where o.id = :id and o.status = 'PENDING_PAYMENT'")
  int updateIfPending(@Param("id") String id, @Param("status") String status, @Param("now") LocalDateTime now);
}
