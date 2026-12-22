package com.blinkut.catalog.repository;

import com.blinkut.catalog.entity.ProductView;
import com.blinkut.catalog.entity.ProductViewId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductViewRepository extends JpaRepository<ProductView, ProductViewId> {
  List<ProductView> findByStoreId(String storeId);
}
