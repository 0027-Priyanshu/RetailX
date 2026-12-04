package com.retailhigh.service.catalogue;

import com.retailhigh.common.PatchField;
import com.retailhigh.dto.BrandDtos.BrandListResponse;
import com.retailhigh.dto.BrandDtos.BrandResponse;
import com.retailhigh.dto.BrandDtos.CreateBrandRequest;
import com.retailhigh.dto.BrandDtos.UpdateBrandRequest;
import com.retailhigh.entity.BrandEntity;
import com.retailhigh.exception.BadRequestException;
import com.retailhigh.exception.ConflictException;
import com.retailhigh.exception.NotFoundException;
import com.retailhigh.repository.jpa.BrandJpaRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
public class BrandService {

    private final BrandJpaRepository brandJpaRepository;

    public BrandService(BrandJpaRepository brandJpaRepository) {
        this.brandJpaRepository = brandJpaRepository;
    }

    @Transactional(readOnly = true)
    public BrandListResponse listBrands(boolean activeOnly, String query) {
        String trimmedQuery = query == null ? null : query.trim();
        List<BrandEntity> entities;
        if (trimmedQuery != null && !trimmedQuery.isEmpty()) {
            entities = activeOnly
                    ? brandJpaRepository.findByActiveTrueAndNameContainingIgnoreCaseOrderByNameAscIdAsc(trimmedQuery)
                    : brandJpaRepository.findByNameContainingIgnoreCaseOrderByNameAscIdAsc(trimmedQuery);
        } else {
            entities = activeOnly
                    ? brandJpaRepository.findByActiveTrueOrderByNameAscIdAsc()
                    : brandJpaRepository.findAllByOrderByNameAscIdAsc();
        }
        return new BrandListResponse(entities.stream().map(BrandResponse::from).toList());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BrandResponse createBrand(CreateBrandRequest request) {
        String name = normalizeNonBlank(request.name(), "name", 120);
        String slug = normalizeSlug(request.slug());
        boolean active = request.isActive() == null || request.isActive();

        if (brandJpaRepository.existsByName(name)) {
            throw new ConflictException("DUPLICATE_NAME", "A brand with this name already exists");
        }
        if (brandJpaRepository.existsBySlug(slug)) {
            throw new ConflictException("DUPLICATE_SLUG", "A brand with this slug already exists");
        }

        BrandEntity entity = new BrandEntity(name, slug, active);
        try {
            return BrandResponse.from(brandJpaRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw mapConstraintConflict(ex);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BrandResponse updateBrand(UUID brandId, UpdateBrandRequest request) {
        if (!request.hasAnyField()) {
            throw new BadRequestException("VALIDATION_ERROR", "At least one field must be provided for update");
        }

        BrandEntity entity = brandJpaRepository.findById(brandId)
                .orElseThrow(() -> new NotFoundException("BRAND_NOT_FOUND", "Brand not found"));

        if (request.name().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "name cannot be null");
        }
        if (request.name() instanceof PatchField.Value<String> nameVal) {
            String newName = normalizeNonBlank(nameVal.value(), "name", 120);
            if (!Objects.equals(entity.getName(), newName) && brandJpaRepository.existsByName(newName)) {
                throw new ConflictException("DUPLICATE_NAME", "A brand with this name already exists");
            }
            entity.setName(newName);
        }

        if (request.slug().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "slug cannot be null");
        }
        if (request.slug() instanceof PatchField.Value<String> slugVal) {
            String newSlug = normalizeSlug(slugVal.value());
            if (!Objects.equals(entity.getSlug(), newSlug) && brandJpaRepository.existsBySlug(newSlug)) {
                throw new ConflictException("DUPLICATE_SLUG", "A brand with this slug already exists");
            }
            entity.setSlug(newSlug);
        }

        if (request.isActive().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "is_active cannot be null");
        }
        if (request.isActive() instanceof PatchField.Value<Boolean> activeVal) {
            entity.setActive(activeVal.value());
        }

        try {
            return BrandResponse.from(brandJpaRepository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException ex) {
            throw mapConstraintConflict(ex);
        }
    }

    private static ConflictException mapConstraintConflict(DataIntegrityViolationException ex) {
        String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
        if (msg.contains("brands_name_key")) {
            return new ConflictException("DUPLICATE_NAME", "A brand with this name already exists");
        }
        return new ConflictException("DUPLICATE_SLUG", "A brand with this slug already exists");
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
}
