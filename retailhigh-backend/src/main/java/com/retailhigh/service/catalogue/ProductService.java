package com.retailhigh.service.catalogue;

import com.retailhigh.common.PatchField;
import com.retailhigh.config.TimeConfig;
import com.retailhigh.dto.PagedResponse;
import com.retailhigh.dto.ProductDtos.CreateProductRequest;
import com.retailhigh.dto.ProductDtos.ProductResponse;
import com.retailhigh.dto.ProductDtos.StoreAvailabilitySummary;
import com.retailhigh.dto.ProductDtos.UpdateProductRequest;
import com.retailhigh.entity.BrandEntity;
import com.retailhigh.entity.CategoryEntity;
import com.retailhigh.entity.ProductEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.exception.BadRequestException;
import com.retailhigh.exception.ConflictException;
import com.retailhigh.exception.NotFoundException;
import com.retailhigh.exception.UnprocessableEntityException;
import com.retailhigh.repository.jdbc.ProductSearchJdbcRepository;
import com.retailhigh.repository.jpa.BrandJpaRepository;
import com.retailhigh.repository.jpa.CategoryJpaRepository;
import com.retailhigh.repository.jpa.ProductJpaRepository;
import com.retailhigh.security.AuthenticatedUser;
import com.retailhigh.security.StoreAccessGuard;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.Objects;
import java.util.UUID;

@Service
public class ProductService {

    private final ProductJpaRepository productJpaRepository;
    private final BrandJpaRepository brandJpaRepository;
    private final CategoryJpaRepository categoryJpaRepository;
    private final ProductSearchJdbcRepository productSearchJdbcRepository;
    private final StoreAccessGuard storeAccessGuard;

    public ProductService(
            ProductJpaRepository productJpaRepository,
            BrandJpaRepository brandJpaRepository,
            CategoryJpaRepository categoryJpaRepository,
            ProductSearchJdbcRepository productSearchJdbcRepository,
            StoreAccessGuard storeAccessGuard
    ) {
        this.productJpaRepository = productJpaRepository;
        this.brandJpaRepository = brandJpaRepository;
        this.categoryJpaRepository = categoryJpaRepository;
        this.productSearchJdbcRepository = productSearchJdbcRepository;
        this.storeAccessGuard = storeAccessGuard;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProductResponse createProduct(CreateProductRequest request) {
        String sku = normalizeNonBlank(request.sku(), "sku", 64);
        String barcode = normalizeNullableBarcode(request.barcode());
        String name = normalizeNonBlank(request.name(), "name", 255);
        String description = normalizeNullableText(request.description());
        String unitLabel = normalizeNonBlank(request.unitLabel(), "unit_label", 40);

        validatePricingAndPack(request.mrpPaise(), request.sellingPricePaise(), request.gstBps(), request.packSize());

        BrandEntity brand = brandJpaRepository.findById(request.brandId())
                .orElseThrow(() -> new UnprocessableEntityException("INVALID_REFERENCE", "Referenced brand does not exist"));
        CategoryEntity category = categoryJpaRepository.findById(request.categoryId())
                .orElseThrow(() -> new UnprocessableEntityException("INVALID_REFERENCE", "Referenced category does not exist"));

        if (productJpaRepository.existsBySku(sku)) {
            throw new ConflictException("DUPLICATE_SKU", "A product with this SKU already exists");
        }
        if (barcode != null && productJpaRepository.existsByBarcode(barcode)) {
            throw new ConflictException("DUPLICATE_BARCODE", "A product with this barcode already exists");
        }

        boolean active = request.isActive() == null || request.isActive();
        ProductEntity entity = new ProductEntity(
                sku,
                barcode,
                name,
                description,
                brand.getId(),
                category.getId(),
                request.mrpPaise(),
                request.sellingPricePaise(),
                request.gstBps().shortValue(),
                unitLabel,
                request.packSize(),
                active
        );

        try {
            ProductEntity saved = productJpaRepository.saveAndFlush(entity);
            return toResponse(saved, brand.getName(), category.getName(), null);
        } catch (DataIntegrityViolationException ex) {
            throw mapUniqueConflict(ex);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProductResponse updateProduct(UUID productId, UpdateProductRequest request) {
        if (!request.hasAnyField()) {
            throw new BadRequestException("VALIDATION_ERROR", "At least one field must be provided for update");
        }

        ProductEntity entity = productJpaRepository.findById(productId)
                .orElseThrow(() -> new NotFoundException("PRODUCT_NOT_FOUND", "Product not found"));

        if (request.sku().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "sku cannot be null");
        }
        if (request.sku() instanceof PatchField.Value<String> skuVal) {
            String newSku = normalizeNonBlank(skuVal.value(), "sku", 64);
            if (!Objects.equals(entity.getSku(), newSku) && productJpaRepository.existsBySku(newSku)) {
                throw new ConflictException("DUPLICATE_SKU", "A product with this SKU already exists");
            }
            entity.setSku(newSku);
        }

        if (request.barcode().isNull()) {
            entity.setBarcode(null);
        } else if (request.barcode() instanceof PatchField.Value<String> barcodeVal) {
            String newBarcode = normalizeNullableBarcode(barcodeVal.value());
            if (newBarcode != null && !Objects.equals(entity.getBarcode(), newBarcode)
                    && productJpaRepository.existsByBarcode(newBarcode)) {
                throw new ConflictException("DUPLICATE_BARCODE", "A product with this barcode already exists");
            }
            entity.setBarcode(newBarcode);
        }

        if (request.name().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "name cannot be null");
        }
        if (request.name() instanceof PatchField.Value<String> nameVal) {
            entity.setName(normalizeNonBlank(nameVal.value(), "name", 255));
        }

        if (request.description().isNull()) {
            entity.setDescription(null);
        } else if (request.description() instanceof PatchField.Value<String> descVal) {
            entity.setDescription(normalizeNullableText(descVal.value()));
        }

        if (request.brandId().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "brand_id cannot be null");
        }
        if (request.brandId() instanceof PatchField.Value<UUID> brandVal) {
            if (!brandJpaRepository.existsById(brandVal.value())) {
                throw new UnprocessableEntityException("INVALID_REFERENCE", "Referenced brand does not exist");
            }
            entity.setBrandId(brandVal.value());
        }

        if (request.categoryId().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "category_id cannot be null");
        }
        if (request.categoryId() instanceof PatchField.Value<UUID> catVal) {
            if (!categoryJpaRepository.existsById(catVal.value())) {
                throw new UnprocessableEntityException("INVALID_REFERENCE", "Referenced category does not exist");
            }
            entity.setCategoryId(catVal.value());
        }

        if (request.mrpPaise().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "mrp_paise cannot be null");
        }
        int newMrp = entity.getMrpPaise();
        if (request.mrpPaise() instanceof PatchField.Value<Integer> mrpVal) {
            newMrp = mrpVal.value();
        }

        if (request.sellingPricePaise().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "selling_price_paise cannot be null");
        }
        int newSelling = entity.getSellingPricePaise();
        if (request.sellingPricePaise() instanceof PatchField.Value<Integer> sellVal) {
            newSelling = sellVal.value();
        }

        if (request.gstBps().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "gst_bps cannot be null");
        }
        int newGst = entity.getGstBps();
        if (request.gstBps() instanceof PatchField.Value<Integer> gstVal) {
            newGst = gstVal.value();
        }

        if (request.unitLabel().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "unit_label cannot be null");
        }
        if (request.unitLabel() instanceof PatchField.Value<String> unitVal) {
            entity.setUnitLabel(normalizeNonBlank(unitVal.value(), "unit_label", 40));
        }

        BigDecimal newPackSize = entity.getPackSize();
        if (request.packSize().isNull()) {
            newPackSize = null;
        } else if (request.packSize() instanceof PatchField.Value<BigDecimal> packVal) {
            newPackSize = packVal.value();
        }

        validatePricingAndPack(newMrp, newSelling, newGst, newPackSize);
        entity.setMrpPaise(newMrp);
        entity.setSellingPricePaise(newSelling);
        entity.setGstBps((short) newGst);
        entity.setPackSize(newPackSize);

        if (request.isActive().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "is_active cannot be null");
        }
        if (request.isActive() instanceof PatchField.Value<Boolean> activeVal) {
            entity.setActive(activeVal.value());
        }

        try {
            ProductEntity saved = productJpaRepository.saveAndFlush(entity);
            String brandName = brandJpaRepository.findById(saved.getBrandId()).map(BrandEntity::getName).orElse("");
            String categoryName = categoryJpaRepository.findById(saved.getCategoryId()).map(CategoryEntity::getName).orElse("");
            return toResponse(saved, brandName, categoryName, null);
        } catch (DataIntegrityViolationException ex) {
            throw mapUniqueConflict(ex);
        }
    }

    @Transactional(readOnly = true)
    public ProductResponse getProduct(AuthenticatedUser user, UUID productId, UUID requestedStoreId) {
        UUID effectiveStoreId = storeAccessGuard.resolveForProductAccess(user, requestedStoreId);
        boolean includeInactive = user.role() == UserRole.ADMIN;
        return productSearchJdbcRepository.findProductById(productId, effectiveStoreId, user.role(), includeInactive)
                .orElseThrow(() -> new NotFoundException("PRODUCT_NOT_FOUND", "Product not found"));
    }

    public PagedResponse<ProductResponse> searchProducts(
            AuthenticatedUser user,
            String q,
            String mode,
            boolean fuzzy,
            UUID categoryId,
            UUID brandId,
            UUID requestedStoreId,
            boolean inStockOnly,
            Integer minPricePaise,
            Integer maxPricePaise,
            String sort,
            String dir,
            int limit,
            String cursor
    ) {
        UUID effectiveStoreId = storeAccessGuard.resolveForProductAccess(user, requestedStoreId);
        return productSearchJdbcRepository.search(
                user.role(),
                q,
                mode,
                fuzzy,
                categoryId,
                brandId,
                effectiveStoreId,
                inStockOnly,
                minPricePaise,
                maxPricePaise,
                sort,
                dir,
                limit,
                cursor
        );
    }

    private static void validatePricingAndPack(int mrpPaise, int sellingPricePaise, int gstBps, BigDecimal packSize) {
        if (mrpPaise <= 0) {
            throw new BadRequestException("VALIDATION_ERROR", "mrp_paise must be positive");
        }
        if (sellingPricePaise <= 0) {
            throw new BadRequestException("VALIDATION_ERROR", "selling_price_paise must be positive");
        }
        if (sellingPricePaise > mrpPaise) {
            throw new BadRequestException("VALIDATION_ERROR", "selling_price_paise must not exceed mrp_paise");
        }
        if (gstBps < 0 || gstBps > 2800) {
            throw new BadRequestException("VALIDATION_ERROR", "gst_bps must be between 0 and 2800");
        }
        if (packSize != null && packSize.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("VALIDATION_ERROR", "pack_size must be positive");
        }
    }

    private static ConflictException mapUniqueConflict(DataIntegrityViolationException ex) {
        String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
        if (msg.contains("products_barcode_key")) {
            return new ConflictException("DUPLICATE_BARCODE", "A product with this barcode already exists");
        }
        return new ConflictException("DUPLICATE_SKU", "A product with this SKU already exists");
    }

    private static String normalizeNonBlank(String raw, String field, int maxLen) {
        String trimmed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        if (trimmed.isEmpty() || trimmed.length() > maxLen) {
            throw new BadRequestException("VALIDATION_ERROR", field + " must be between 1 and " + maxLen + " characters");
        }
        return trimmed;
    }

    private static String normalizeNullableBarcode(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 64) {
            throw new BadRequestException("VALIDATION_ERROR", "barcode must not exceed 64 characters");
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

    private static ProductResponse toResponse(
            ProductEntity entity,
            String brandName,
            String categoryName,
            StoreAvailabilitySummary availability
    ) {
        return new ProductResponse(
                entity.getId(),
                entity.getSku(),
                entity.getBarcode(),
                entity.getName(),
                entity.getDescription(),
                entity.getBrandId(),
                brandName,
                entity.getCategoryId(),
                categoryName,
                entity.getMrpPaise(),
                entity.getSellingPricePaise(),
                entity.getGstBps(),
                entity.getUnitLabel(),
                entity.getPackSize(),
                entity.isActive(),
                availability,
                TimeConfig.formatIst(entity.getCreatedAt()),
                TimeConfig.formatIst(entity.getUpdatedAt())
        );
    }
}
