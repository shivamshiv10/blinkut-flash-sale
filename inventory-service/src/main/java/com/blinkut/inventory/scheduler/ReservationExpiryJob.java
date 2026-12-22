package com.blinkut.inventory.scheduler;

import com.blinkut.inventory.service.InventoryService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ReservationExpiryJob {
  private final InventoryService inventoryService;

  public ReservationExpiryJob(InventoryService inventoryService) {
    this.inventoryService = inventoryService;
  }

  @Scheduled(fixedDelay = 2000)
  public void expire() {
    inventoryService.expireDue();
  }
}
