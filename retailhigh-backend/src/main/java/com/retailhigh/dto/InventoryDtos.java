package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.retailhigh.common.PatchField;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

public final class InventoryDtos {

    private InventoryDtos() {
    }

    @Schema(description = "Create store inventory record (ADMIN, STORE_MANAGER, STAFF)")
    public record CreateInventoryRequest(
            @JsonProperty("store_id")
            @Schema(description = "Target store UUID (required for ADMIN; optional/auto-scoped for STAFF/STORE_MANAGER)", format = "uuid", nullable = true)
            UUID storeId,

            @JsonProperty("product_id")
            @NotNull(message = "product_id is required")
            @Schema(description = "Product UUID", format = "uuid")
            UUID productId,

            @JsonProperty("quantity_on_hand")
            @NotNull(message = "quantity_on_hand is required")
            @Min(value = 0, message = "quantity_on_hand must be non-negative")
            @Schema(description = "Initial physical stock quantity (>= 0)", format = "int32", example = "50")
            Integer quantityOnHand,

            @JsonProperty("reserved_quantity")
            @Min(value = 0, message = "reserved_quantity must be non-negative")
            @Schema(description = "Initial reserved stock quantity (>= 0, <= quantity_on_hand; defaults to 0)", format = "int32", example = "0", nullable = true)
            Integer reservedQuantity,

            @JsonProperty("reorder_threshold")
            @Min(value = 0, message = "reorder_threshold must be non-negative")
            @Schema(description = "Low-stock reorder threshold (>= 0; defaults to 10)", format = "int32", example = "10", nullable = true)
            Integer reorderThreshold,

            @JsonProperty("expiry_date")
            @Schema(description = "Optional expiry date (ISO-8601 YYYY-MM-DD)", format = "date", example = "2027-06-30", nullable = true)
            LocalDate expiryDate,

            @JsonProperty("aisle_location")
            @Size(max = 64, message = "aisle_location must not exceed 64 characters")
            @Schema(description = "Optional aisle/shelf location (max 64 chars)", example = "Aisle-04-B2", nullable = true)
            String aisleLocation
    ) {
    }

    @Schema(description = "Atomic partial update payload for store inventory")
    public record PatchInventoryRequest(
            @JsonProperty("quantity_delta")
            @Schema(description = "Signed delta applied to quantity_on_hand", format = "int32", example = "10", nullable = true)
            PatchField<Integer> quantityDelta,

            @JsonProperty("reserved_delta")
            @Schema(description = "Signed delta applied to reserved_quantity", format = "int32", example = "2", nullable = true)
            PatchField<Integer> reservedDelta,

            @JsonProperty("reorder_threshold")
            @Schema(description = "Non-negative reorder threshold (>= 0)", format = "int32", example = "15", nullable = true)
            PatchField<Integer> reorderThreshold,

            @JsonProperty("expiry_date")
            @Schema(description = "Expiry date (ISO-8601 YYYY-MM-DD) or null to clear", format = "date", example = "2027-06-30", nullable = true)
            PatchField<LocalDate> expiryDate,

            @JsonProperty("aisle_location")
            @Schema(description = "Aisle/shelf location or null to clear (max 40 chars)", example = "Aisle-04-B2", nullable = true)
            PatchField<String> aisleLocation,

            @JsonProperty("expected_version")
            @Schema(description = "Optional optimistic concurrency lock version", format = "int64", example = "1", nullable = true)
            PatchField<Long> expectedVersion
    ) {
        public PatchInventoryRequest {
            quantityDelta = PatchField.orOmitted(quantityDelta);
            reservedDelta = PatchField.orOmitted(reservedDelta);
            reorderThreshold = PatchField.orOmitted(reorderThreshold);
            expiryDate = PatchField.orOmitted(expiryDate);
            aisleLocation = PatchField.orOmitted(aisleLocation);
            expectedVersion = PatchField.orOmitted(expectedVersion);
        }

        public boolean hasAnyMeaningfulField() {
            return quantityDelta.isPresent()
                    || reservedDelta.isPresent()
                    || reorderThreshold.isPresent()
                    || expiryDate.isPresent()
                    || aisleLocation.isPresent();
        }
    }

    @Schema(description = "Store inventory record")
    public record InventoryResponse(
            UUID id,
            @JsonProperty("store_id")
            UUID storeId,
            @JsonProperty("product_id")
            UUID productId,
            @JsonProperty("quantity_on_hand")
            int quantityOnHand,
            @JsonProperty("reserved_quantity")
            int reservedQuantity,
            @JsonProperty("available_quantity")
            int availableQuantity,
            @JsonProperty("reorder_threshold")
            int reorderThreshold,
            @JsonProperty("expiry_date")
            LocalDate expiryDate,
            @JsonProperty("aisle_location")
            String aisleLocation,
            long version,
            @JsonProperty("created_at")
            @Schema(description = "IST ISO-8601 timestamp", example = "2026-12-02T15:30:00+05:30")
            String createdAt,
            @JsonProperty("updated_at")
            @Schema(description = "IST ISO-8601 timestamp", example = "2026-12-02T15:30:00+05:30")
            String updatedAt
    ) {
    }
}
