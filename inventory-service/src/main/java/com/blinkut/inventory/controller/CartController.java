package com.blinkut.inventory.controller;

import com.blinkut.inventory.dto.ReserveRequest;
import com.blinkut.inventory.dto.ReserveResponse;
import com.blinkut.inventory.service.InventoryService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cart")
public class CartController {
  private final InventoryService inventoryService;

  public CartController(InventoryService inventoryService) {
    this.inventoryService = inventoryService;
  }

  @PostMapping("/reserve")
  public ReserveResponse reserve(@RequestBody ReserveRequest request, HttpServletRequest httpRequest) {
    String userId = (String) httpRequest.getAttribute("userId");
    return inventoryService.reserve(userId, request);
  }
}
