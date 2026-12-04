package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.retailhigh.common.PatchField;
import com.retailhigh.config.TimeConfig;
import com.retailhigh.entity.BrandEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public final class BrandDtos {

    private BrandDtos() {
    }

    public record CreateBrandRequest(
            @NotBlank(message = "name is required")
            @Size(max = 120, message = "name must not exceed 120 characters")
            @Schema(example = "Aashirvaad")
            String name,

            @NotBlank(message = "slug is required")
            @Size(max = 140, message = "slug must not exceed 140 characters")
            @Schema(example = "aashirvaad")
            String slug,

            @JsonProperty("is_active")
            Boolean isActive
    ) {
    }

    @Schema(description = "Partial brand update payload")
    public record UpdateBrandRequest(
            @Schema(description = "Brand display name", example = "Aashirvaad Select", nullable = true)
            PatchField<String> name,
            @Schema(description = "Unique URL slug", example = "aashirvaad-select", nullable = true)
            PatchField<String> slug,
            @JsonProperty("is_active")
            @Schema(description = "Active flag", example = "true", nullable = true)
            PatchField<Boolean> isActive
    ) {
        public UpdateBrandRequest {
            name = PatchField.orOmitted(name);
            slug = PatchField.orOmitted(slug);
            isActive = PatchField.orOmitted(isActive);
        }

        public boolean hasAnyField() {
            return name.isPresent() || slug.isPresent() || isActive.isPresent();
        }
    }

    public record BrandResponse(
            UUID id,
            String name,
            String slug,
            @JsonProperty("is_active")
            boolean isActive,
            @JsonProperty("created_at")
            String createdAt,
            @JsonProperty("updated_at")
            String updatedAt
    ) {
        public static BrandResponse from(BrandEntity entity) {
            return new BrandResponse(
                    entity.getId(),
                    entity.getName(),
                    entity.getSlug(),
                    entity.isActive(),
                    TimeConfig.formatIst(entity.getCreatedAt()),
                    TimeConfig.formatIst(entity.getUpdatedAt())
            );
        }
    }

    public record BrandListResponse(List<BrandResponse> items) {
    }
}
