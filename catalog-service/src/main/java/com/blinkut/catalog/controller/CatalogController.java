package com.blinkut.catalog.controller;

import com.blinkut.catalog.config.BlinkutProperties;
import com.blinkut.catalog.dto.StoreProductsResponse;
import com.blinkut.catalog.service.CatalogService;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class CatalogController {
  private final CatalogService catalogService;
  private final BlinkutProperties properties;

  public CatalogController(CatalogService catalogService, BlinkutProperties properties) {
    this.catalogService = catalogService;
    this.properties = properties;
  }

  @GetMapping("/stores/{storeId}/products")
  public StoreProductsResponse products(@PathVariable String storeId) {
    return catalogService.products(storeId);
  }

  @PostMapping("/eval/replay")
  public Map<String, String> replay() {
    if (!properties.isEvalEnabled()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    catalogService.replay();
    return Map.of("status", "replayed");
  }
}
