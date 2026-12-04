package com.retailhigh.repository.jpa;

import com.retailhigh.entity.ProductEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ProductJpaRepository extends JpaRepository<ProductEntity, UUID> {

    boolean existsBySku(String sku);

    boolean existsByBarcode(String barcode);
}
