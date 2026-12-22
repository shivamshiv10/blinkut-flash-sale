package com.blinkut.inventory.controller;

import com.blinkut.inventory.config.BlinkutProperties;
import com.blinkut.inventory.dto.SetupRequest;
import com.blinkut.inventory.dto.SetupResponse;
import com.blinkut.inventory.exception.ApiException;
import com.blinkut.inventory.service.InventoryService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/eval")
public class EvalController {
  private final InventoryService inventoryService;
  private final BlinkutProperties properties;

  public EvalController(InventoryService inventoryService, BlinkutProperties properties) {
    this.inventoryService = inventoryService;
    this.properties = properties;
  }

  @PostMapping("/setup")
  public SetupResponse setup(@RequestBody SetupRequest request) {
    if (!properties.isEvalEnabled()) {
      throw new ApiException(404, "NOT_FOUND", "Eval endpoints are disabled");
    }
    return inventoryService.setup(request);
  }
}
