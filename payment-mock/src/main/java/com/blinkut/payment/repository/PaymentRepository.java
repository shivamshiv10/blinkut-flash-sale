package com.blinkut.payment.repository;

import com.blinkut.payment.entity.Payment;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, String> {
  Optional<Payment> findByOrderId(String orderId);

  List<Payment> findByStatusAndWebhookDueAtBefore(String status, LocalDateTime now);
}
