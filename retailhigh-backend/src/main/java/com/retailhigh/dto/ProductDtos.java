package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.retailhigh.common.PatchField;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public final class ProductDtos {

    private ProductDtos() {
    }

    public record CreateProductRequest(
            @NotBlank(message = "sku is required")
            @Size(max = 64, message = "sku must not exceed 64 characters")
            @Schema(example = "ATTA-ASH-5KG")
            String sku,

            @Size(max = 64, message = "barcode must not exceed 64 characters")
            @Schema(example = "8901725123456")
            String barcode,

            @NotBlank(message = "name is required")
            @Size(max = 255, message = "name must not exceed 255 characters")
            @Schema(example = "Aashirvaad Shudh Chakki Atta 5 kg")
            String name,

            String description,

            @NotNull(message = "brand_id is required")
            @JsonProperty("brand_id")
            UUID brandId,

            @NotNull(message = "category_id is required")
            @JsonProperty("category_id")
            UUID categoryId,

            @NotNull(message = "mrp_paise is required")
            @Min(value = 1, message = "mrp_paise must be positive")
            @JsonProperty("mrp_paise")
            @Schema(example = "28500")
            Integer mrpPaise,

            @NotNull(message = "selling_price_paise is required")
            @Min(value = 1, message = "selling_price_paise must be positive")
            @JsonProperty("selling_price_paise")
            @Schema(example = "25900")
            Integer sellingPricePaise,

            @NotNull(message = "gst_bps is required")
            @Min(value = 0, message = "gst_bps must be between 0 and 2800")
            @Max(value = 2800, message = "gst_bps must be between 0 and 2800")
            @JsonProperty("gst_bps")
            @Schema(example = "500")
            Integer gstBps,

            @NotBlank(message = "unit_label is required")
            @Size(max = 40, message = "unit_label must not exceed 40 characters")
            @JsonProperty("unit_label")
            @Schema(example = "5 kg")
            String unitLabel,

            @DecimalMin(value = "0.001", message = "pack_size must be positive")
            @JsonProperty("pack_size")
            @Schema(example = "5.000")
            BigDecimal packSize,

            @JsonProperty("is_active")
            Boolean isActive
    ) {
    }

    @Schema(description = "Partial product update payload")
    public record UpdateProductRequest(
            @Schema(description = "Unique SKU", nullable = true)
            PatchField<String> sku,
            @Schema(description = "Unique barcode or null", nullable = true)
            PatchField<String> barcode,
            @Schema(description = "Product name", nullable = true)
            PatchField<String> name,
            @Schema(description = "Product description or null", nullable = true)
            PatchField<String> description,
            @JsonProperty("brand_id")
            @Schema(description = "Brand UUID", format = "uuid", nullable = true)
            PatchField<UUID> brandId,
            @JsonProperty("category_id")
            @Schema(description = "Category UUID", format = "uuid", nullable = true)
            PatchField<UUID> categoryId,
            @JsonProperty("mrp_paise")
            @Schema(description = "MRP in paise (> 0)", format = "int32", nullable = true)
            PatchField<Integer> mrpPaise,
            @JsonProperty("selling_price_paise")
            @Schema(description = "Selling price in paise (<= mrp_paise)", format = "int32", nullable = true)
            PatchField<Integer> sellingPricePaise,
            @JsonProperty("gst_bps")
            @Schema(description = "GST in basis points (0..2800)", format = "int32", nullable = true)
            PatchField<Integer> gstBps,
            @JsonProperty("unit_label")
            @Schema(description = "Unit label (e.g. 5 kg)", nullable = true)
            PatchField<String> unitLabel,
            @JsonProperty("pack_size")
            @Schema(description = "Numeric pack size or null", nullable = true)
            PatchField<BigDecimal> packSize,
            @JsonProperty("is_active")
            @Schema(description = "Active flag", nullable = true)
            PatchField<Boolean> isActive
    ) {
        public UpdateProductRequest {
            sku = PatchField.orOmitted(sku);
            barcode = PatchField.orOmitted(barcode);
            name = PatchField.orOmitted(name);
            description = PatchField.orOmitted(description);
            brandId = PatchField.orOmitted(brandId);
            categoryId = PatchField.orOmitted(categoryId);
            mrpPaise = PatchField.orOmitted(mrpPaise);
            sellingPricePaise = PatchField.orOmitted(sellingPricePaise);
            gstBps = PatchField.orOmitted(gstBps);
            unitLabel = PatchField.orOmitted(unitLabel);
            packSize = PatchField.orOmitted(packSize);
            isActive = PatchField.orOmitted(isActive);
        }

        public boolean hasAnyField() {
            return sku.isPresent() || barcode.isPresent() || name.isPresent() || description.isPresent()
                    || brandId.isPresent() || categoryId.isPresent() || mrpPaise.isPresent()
                    || sellingPricePaise.isPresent() || gstBps.isPresent() || unitLabel.isPresent()
                    || packSize.isPresent() || isActive.isPresent();
        }
    }

    public record StoreAvailabilitySummary(
            @JsonProperty("store_id")
            UUID storeId,
            @JsonProperty("in_stock")
            boolean inStock,
            @JsonProperty("available_quantity")
            int availableQuantity,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("expiry_date")
            @Schema(description = "Earliest/tracked expiry date (redacted for CUSTOMER role)")
            LocalDate expiryDate
    ) {
    }

    public record ProductResponse(
            UUID id,
            String sku,
            String barcode,
            String name,
            String description,
            @JsonProperty("brand_id")
            UUID brandId,
            @JsonProperty("brand_name")
            String brandName,
            @JsonProperty("category_id")
            UUID categoryId,
            @JsonProperty("category_name")
            String categoryName,
            @JsonProperty("mrp_paise")
            int mrpPaise,
            @JsonProperty("selling_price_paise")
            int sellingPricePaise,
            @JsonProperty("gst_bps")
            int gstBps,
            @JsonProperty("unit_label")
            String unitLabel,
            @JsonProperty("pack_size")
            BigDecimal packSize,
            @JsonProperty("is_active")
            boolean isActive,
            @JsonProperty("store_availability")
            StoreAvailabilitySummary storeAvailability,
            @JsonProperty("created_at")
            String createdAt,
            @JsonProperty("updated_at")
            String updatedAt
    ) {
    }
}
