package com.blinkut.inventory.controller;

import com.blinkut.inventory.config.BlinkutProperties;
import com.blinkut.inventory.dto.EvalConfigRequest;
import com.blinkut.inventory.dto.SetupRequest;
import com.blinkut.inventory.dto.SetupResponse;
import com.blinkut.inventory.exception.ApiException;
import com.blinkut.inventory.service.InventoryService;
import com.blinkut.inventory.service.WaitingRoom;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/eval")
public class EvalController {
  private final InventoryService inventoryService;
  private final BlinkutProperties properties;
  private final WaitingRoom waitingRoom;

  public EvalController(
      InventoryService inventoryService, BlinkutProperties properties, WaitingRoom waitingRoom) {
    this.inventoryService = inventoryService;
    this.properties = properties;
    this.waitingRoom = waitingRoom;
  }

  @PostMapping("/setup")
  public SetupResponse setup(@RequestBody SetupRequest request) {
    if (!properties.isEvalEnabled()) {
      throw new ApiException(404, "NOT_FOUND", "Eval endpoints are disabled");
    }
    return inventoryService.setup(request);
  }

  @PostMapping("/config")
  public Map<String, Integer> config(@RequestBody EvalConfigRequest request) {
    if (!properties.isEvalEnabled()) {
      throw new ApiException(404, "NOT_FOUND", "Eval endpoints are disabled");
    }
    if (request.getReserveMaxInflight() == null || request.getReserveMaxInflight() < 1) {
      throw new ApiException(400, "BAD_REQUEST", "reserve_max_inflight must be >= 1");
    }
    waitingRoom.setMaxInflight(request.getReserveMaxInflight());
    return Map.of("reserve_max_inflight", waitingRoom.currentMaxInflight());
  }
}
