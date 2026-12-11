package com.retailhigh.repository.jpa;

import com.retailhigh.entity.BrandEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BrandJpaRepository extends JpaRepository<BrandEntity, UUID> {

    boolean existsByName(String name);

    boolean existsBySlug(String slug);

    Optional<BrandEntity> findBySlug(String slug);

    Optional<BrandEntity> findByName(String name);

    List<BrandEntity> findByActiveTrueOrderByNameAscIdAsc();

    List<BrandEntity> findAllByOrderByNameAscIdAsc();

    List<BrandEntity> findByActiveTrueAndNameContainingIgnoreCaseOrderByNameAscIdAsc(String q);

    List<BrandEntity> findByNameContainingIgnoreCaseOrderByNameAscIdAsc(String q);
}
