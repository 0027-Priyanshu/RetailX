package com.retailhigh.repository.jpa;

import com.retailhigh.entity.InventoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface InventoryJpaRepository extends JpaRepository<InventoryEntity, UUID> {

    boolean existsByStoreIdAndProductId(UUID storeId, UUID productId);
}
