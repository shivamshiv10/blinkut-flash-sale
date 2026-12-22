package com.blinkut.catalog.service;

import com.blinkut.catalog.dto.StoreProductsResponse;

public interface CatalogService {
  StoreProductsResponse products(String storeId);

  void applyEvent(String json);

  void replay();
}
