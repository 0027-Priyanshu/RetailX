package com.retailhigh.repository.jpa;

import com.retailhigh.entity.CategoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CategoryJpaRepository extends JpaRepository<CategoryEntity, UUID> {

    boolean existsBySlug(String slug);

    Optional<CategoryEntity> findBySlug(String slug);

    List<CategoryEntity> findByActiveTrueOrderByNameAscIdAsc();

    List<CategoryEntity> findAllByOrderByNameAscIdAsc();

    List<CategoryEntity> findByParentIdAndActiveTrueOrderByNameAscIdAsc(UUID parentId);

    List<CategoryEntity> findByParentIdOrderByNameAscIdAsc(UUID parentId);
}
