package com.retailhigh.service.inventory;

import com.retailhigh.common.PatchField;
import com.retailhigh.dto.InventoryDtos.CreateInventoryRequest;
import com.retailhigh.dto.InventoryDtos.InventoryResponse;
import com.retailhigh.dto.InventoryDtos.PatchInventoryRequest;
import com.retailhigh.dto.PagedResponse;
import com.retailhigh.exception.BadRequestException;
import com.retailhigh.exception.NotFoundException;
import com.retailhigh.repository.jdbc.InventoryJdbcRepository;
import com.retailhigh.repository.jdbc.InventoryJdbcRepository.PatchCommand;
import com.retailhigh.repository.jpa.ProductJpaRepository;
import com.retailhigh.security.AuthenticatedUser;
import com.retailhigh.security.StoreAccessGuard;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.UUID;

@Service
public class InventoryService {

    private final InventoryJdbcRepository inventoryJdbcRepository;
    private final ProductJpaRepository productJpaRepository;
    private final StoreAccessGuard storeAccessGuard;

    public InventoryService(
            InventoryJdbcRepository inventoryJdbcRepository,
            ProductJpaRepository productJpaRepository,
            StoreAccessGuard storeAccessGuard
    ) {
        this.inventoryJdbcRepository = inventoryJdbcRepository;
        this.productJpaRepository = productJpaRepository;
        this.storeAccessGuard = storeAccessGuard;
    }

    public InventoryResponse createInventory(AuthenticatedUser user, CreateInventoryRequest request) {
        UUID effectiveStoreId = storeAccessGuard.resolveForInventoryCreate(user, request.storeId());

        int qtyOnHand = request.quantityOnHand();
        int reserved = request.reservedQuantity() != null ? request.reservedQuantity() : 0;
        int reorder = request.reorderThreshold() != null ? request.reorderThreshold() : 10;

        if (qtyOnHand < 0) {
            throw new BadRequestException("VALIDATION_ERROR", "quantity_on_hand must be non-negative");
        }
        if (reserved < 0) {
            throw new BadRequestException("VALIDATION_ERROR", "reserved_quantity must be non-negative");
        }
        if (reserved > qtyOnHand) {
            throw new BadRequestException("VALIDATION_ERROR", "reserved_quantity must not exceed quantity_on_hand");
        }
        if (reorder < 0) {
            throw new BadRequestException("VALIDATION_ERROR", "reorder_threshold must be non-negative");
        }

        String aisle = null;
        if (request.aisleLocation() != null) {
            String trimmed = request.aisleLocation().trim();
            if (trimmed.length() > 64) {
                throw new BadRequestException("VALIDATION_ERROR", "aisle_location must not exceed 64 characters");
            }
            aisle = trimmed.isEmpty() ? null : trimmed;
        }

        if (!productJpaRepository.existsById(request.productId())) {
            throw new NotFoundException("PRODUCT_NOT_FOUND", "Product not found");
        }

        return inventoryJdbcRepository.createInventory(
                effectiveStoreId,
                request.productId(),
                qtyOnHand,
                reserved,
                reorder,
                request.expiryDate(),
                aisle
        );
    }

    public PagedResponse<InventoryResponse> listInventory(
            AuthenticatedUser user,
            UUID requestedStoreId,
            UUID productId,
            boolean lowStockOnly,
            String sort,
            String dir,
            int limit,
            String cursor
    ) {
        UUID effectiveStoreId = storeAccessGuard.resolveForInventoryList(user, requestedStoreId);
        return inventoryJdbcRepository.list(effectiveStoreId, productId, lowStockOnly, sort, dir, limit, cursor);
    }

    public InventoryResponse getInventory(AuthenticatedUser user, UUID inventoryId) {
        UUID scopedStoreId = storeAccessGuard.resolveForInventoryItem(user);
        return inventoryJdbcRepository.findByIdScoped(inventoryId, scopedStoreId)
                .orElseThrow(() -> new NotFoundException("INVENTORY_NOT_FOUND", "Inventory item not found"));
    }

    public InventoryResponse patchInventory(
            AuthenticatedUser user,
            UUID inventoryId,
            PatchInventoryRequest request
    ) {
        UUID scopedStoreId = storeAccessGuard.resolveForInventoryItem(user);

        if (request == null || !request.hasAnyMeaningfulField()) {
            throw new BadRequestException(
                    "VALIDATION_ERROR",
                    "EMPTY_PATCH_REQUEST: At least one inventory mutation field is required"
            );
        }

        if (request.quantityDelta().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "quantity_delta cannot be null");
        }
        Integer qtyDelta = request.quantityDelta() instanceof PatchField.Value<Integer> v ? v.value() : null;

        if (request.reservedDelta().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "reserved_delta cannot be null");
        }
        Integer reservedDelta = request.reservedDelta() instanceof PatchField.Value<Integer> v ? v.value() : null;

        if (request.reorderThreshold().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "reorder_threshold cannot be null");
        }
        boolean hasReorder = request.reorderThreshold().isPresent();
        Integer reorderThreshold = null;
        if (request.reorderThreshold() instanceof PatchField.Value<Integer> v) {
            if (v.value() < 0) {
                throw new BadRequestException("VALIDATION_ERROR", "reorder_threshold must be non-negative");
            }
            reorderThreshold = v.value();
        }

        boolean hasExpiry = request.expiryDate().isPresent();
        LocalDate expiryDate = request.expiryDate() instanceof PatchField.Value<LocalDate> v ? v.value() : null;

        boolean hasAisle = request.aisleLocation().isPresent();
        String aisleLocation = null;
        if (request.aisleLocation() instanceof PatchField.Value<String> v) {
            String trimmed = v.value().trim();
            if (trimmed.length() > 64) {
                throw new BadRequestException("VALIDATION_ERROR", "aisle_location must not exceed 64 characters");
            }
            aisleLocation = trimmed.isEmpty() ? null : trimmed;
        }

        if (request.expectedVersion().isNull()) {
            throw new BadRequestException("VALIDATION_ERROR", "expected_version cannot be null");
        }
        Long expectedVersion = null;
        if (request.expectedVersion() instanceof PatchField.Value<Long> v) {
            if (v.value() < 0) {
                throw new BadRequestException("VALIDATION_ERROR", "expected_version must be non-negative");
            }
            expectedVersion = v.value();
        }

        return inventoryJdbcRepository.atomicPatch(
                inventoryId,
                scopedStoreId,
                new PatchCommand(
                        qtyDelta,
                        reservedDelta,
                        hasReorder,
                        reorderThreshold,
                        hasExpiry,
                        expiryDate,
                        hasAisle,
                        aisleLocation,
                        expectedVersion
                )
        );
    }
}
