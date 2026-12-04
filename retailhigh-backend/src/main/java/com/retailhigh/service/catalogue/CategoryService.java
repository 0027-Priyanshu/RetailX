package com.retailhigh.service.catalogue;

import com.retailhigh.common.PatchField;
import com.retailhigh.dto.CategoryDtos.CategoryListResponse;
import com.retailhigh.dto.CategoryDtos.CategoryResponse;
import com.retailhigh.dto.CategoryDtos.CreateCategoryRequest;
import com.retailhigh.dto.CategoryDtos.UpdateCategoryRequest;
import com.retailhigh.entity.CategoryEntity;
import com.retailhigh.exception.BadRequestException;
import com.retailhigh.exception.ConflictException;
import com.retailhigh.exception.NotFoundException;
import com.retailhigh.exception.UnprocessableEntityException;
import com.retailhigh.repository.jpa.CategoryJpaRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class CategoryService {

    private final CategoryJpaRepository categoryJpaRepository;

    public CategoryService(CategoryJpaRepository categoryJpaRepository) {
        this.categoryJpaRepository = categoryJpaRepository;
    }

    @Transactional(readOnly = true)
    public CategoryListResponse listCategories(UUID parentId, boolean activeOnly) {
        List<CategoryEntity> entities;
        if (parentId != null) {
            entities = activeOnly
                    ? categoryJpaRepository.findByParentIdAndActiveTrueOrderByNameAscIdAsc(parentId)
                    : categoryJpaRepository.findByParentIdOrderByNameAscIdAsc(parentId);
        } else {
            entities = activeOnly
                    ? categoryJpaRepository.findByActiveTrueOrderByNameAscIdAsc()
                    : categoryJpaRepository.findAllByOrderByNameAscIdAsc();
        }
        return new CategoryListResponse(entities.stream().map(CategoryResponse::from).toList());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CategoryResponse createCategory(CreateCategoryRequest request) {
        String name = normalizeNonBlank(request.name(), "name", 120);
        String slug = normalizeSlug(request.slug());
        String description = normalizeNullableText(request.description());
        boolean active = request.isActive() == null || request.isActive();

        if (request.parentId() != null && !categoryJpaRepository.existsById(request.parentId())) {
            throw new UnprocessableEntityException("INVALID_REFERENCE", "Parent category does not exist");
        }
        if (categoryJpaRepository.existsBySlug(slug)) {
            throw new ConflictException("DUPLICATE_SLUG", "A category with this slug already exists");
        }

        CategoryEntity entity = new CategoryEntity(name, slug, request.parentId(), description, active);
        try {
            return CategoryResponse.from(categoryJpaRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("DUPLICATE_SLUG", "A category with this slug already exists");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CategoryResponse updateCategory(UUID categoryId, UpdateCategoryRequest request) {
        if (!request.hasAnyField()) {
            throw new BadRequestException("VALIDATION_ERROR", "At least one field must be provided for update");
        }

        CategoryEntity entity = categoryJpaRepository.findById(categoryId)
                .orElseThrow(() -> new NotFoundException("CATEGORY_NOT_FOUND", "Category not found"));

        if (request.name().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "name cannot be null");
        }
        if (request.name() instanceof PatchField.Value<String> nameVal) {
            entity.setName(normalizeNonBlank(nameVal.value(), "name", 120));
        }

        if (request.slug().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "slug cannot be null");
        }
        if (request.slug() instanceof PatchField.Value<String> slugVal) {
            String newSlug = normalizeSlug(slugVal.value());
            if (!Objects.equals(entity.getSlug(), newSlug) && categoryJpaRepository.existsBySlug(newSlug)) {
                throw new ConflictException("DUPLICATE_SLUG", "A category with this slug already exists");
            }
            entity.setSlug(newSlug);
        }

        if (request.parentId().isNull()) {
            entity.setParentId(null);
        } else if (request.parentId() instanceof PatchField.Value<UUID> parentVal) {
            UUID newParentId = parentVal.value();
            if (newParentId.equals(categoryId)) {
                throw new BadRequestException("VALIDATION_ERROR", "Category cannot be its own parent");
            }
            if (!categoryJpaRepository.existsById(newParentId)) {
                throw new UnprocessableEntityException("INVALID_REFERENCE", "Parent category does not exist");
            }
            assertNoParentCycle(categoryId, newParentId);
            entity.setParentId(newParentId);
        }

        if (request.description().isNull()) {
            entity.setDescription(null);
        } else if (request.description() instanceof PatchField.Value<String> descVal) {
            entity.setDescription(normalizeNullableText(descVal.value()));
        }

        if (request.isActive().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "is_active cannot be null");
        }
        if (request.isActive() instanceof PatchField.Value<Boolean> activeVal) {
            entity.setActive(activeVal.value());
        }

        try {
            return CategoryResponse.from(categoryJpaRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("DUPLICATE_SLUG", "A category with this slug already exists");
        }
    }

    private static String normalizeNonBlank(String raw, String field, int maxLen) {
        String trimmed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        if (trimmed.isEmpty() || trimmed.length() > maxLen) {
            throw new BadRequestException("VALIDATION_ERROR", field + " must be between 1 and " + maxLen + " characters");
        }
        return trimmed;
    }

    private static String normalizeSlug(String raw) {
        String trimmed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty() || trimmed.length() > 140) {
            throw new BadRequestException("VALIDATION_ERROR", "slug must be between 1 and 140 characters");
        }
        return trimmed;
    }

    private static String normalizeNullableText(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private void assertNoParentCycle(UUID categoryId, UUID candidateParentId) {
        Set<UUID> visited = new HashSet<>();
        visited.add(categoryId);
        UUID cursor = candidateParentId;
        for (int depth = 0; depth < 64 && cursor != null; depth++) {
            if (!visited.add(cursor)) {
                throw new BadRequestException("VALIDATION_ERROR", "Category parent assignment would create a hierarchy cycle");
            }
            cursor = categoryJpaRepository.findById(cursor)
                    .map(CategoryEntity::getParentId)
                    .orElse(null);
        }
    }
}
