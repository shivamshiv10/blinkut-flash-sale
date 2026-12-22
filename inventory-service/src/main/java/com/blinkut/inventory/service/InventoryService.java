package com.blinkut.inventory.service;

import com.blinkut.inventory.dto.ReservationResponse;
import com.blinkut.inventory.dto.ReserveRequest;
import com.blinkut.inventory.dto.ReserveResponse;
import com.blinkut.inventory.dto.SetupRequest;
import com.blinkut.inventory.dto.SetupResponse;

public interface InventoryService {
  SetupResponse setup(SetupRequest request);

  ReserveResponse reserve(String userId, ReserveRequest request);

  ReservationResponse confirm(String reservationId);

  ReservationResponse release(String reservationId, String reason);

  ReservationResponse getReservation(String reservationId);

  int expireDue();
}
