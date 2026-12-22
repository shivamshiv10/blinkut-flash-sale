package com.blinkut.inventory.controller;

import com.blinkut.inventory.dto.ReleaseRequest;
import com.blinkut.inventory.dto.ReservationResponse;
import com.blinkut.inventory.service.InventoryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/reservations")
public class InternalReservationController {
  private final InventoryService inventoryService;

  public InternalReservationController(InventoryService inventoryService) {
    this.inventoryService = inventoryService;
  }

  @PostMapping("/{id}/confirm")
  public ReservationResponse confirm(@PathVariable String id) {
    return inventoryService.confirm(id);
  }

  @PostMapping("/{id}/release")
  public ReservationResponse release(@PathVariable String id, @RequestBody(required = false) ReleaseRequest request) {
    String reason = request == null ? "RELEASED" : request.getReason();
    return inventoryService.release(id, reason);
  }

  @GetMapping("/{id}")
  public ReservationResponse get(@PathVariable String id) {
    return inventoryService.getReservation(id);
  }
}
