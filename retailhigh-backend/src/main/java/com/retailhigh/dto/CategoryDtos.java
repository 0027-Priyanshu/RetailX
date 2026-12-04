package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.retailhigh.common.PatchField;
import com.retailhigh.config.TimeConfig;
import com.retailhigh.entity.CategoryEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public final class CategoryDtos {

    private CategoryDtos() {
    }

    public record CreateCategoryRequest(
            @NotBlank(message = "name is required")
            @Size(max = 120, message = "name must not exceed 120 characters")
            @Schema(example = "Flours & Grains")
            String name,

            @NotBlank(message = "slug is required")
            @Size(max = 140, message = "slug must not exceed 140 characters")
            @Schema(example = "flours-grains")
            String slug,

            @JsonProperty("parent_id")
            UUID parentId,

            String description,

            @JsonProperty("is_active")
            Boolean isActive
    ) {
    }

    @Schema(description = "Partial category update payload")
    public record UpdateCategoryRequest(
            @Schema(description = "Category name", nullable = true)
            PatchField<String> name,
            @Schema(description = "Category slug", nullable = true)
            PatchField<String> slug,
            @JsonProperty("parent_id")
            @Schema(description = "Parent category UUID or null for root", format = "uuid", nullable = true)
            PatchField<UUID> parentId,
            @Schema(description = "Category description or null", nullable = true)
            PatchField<String> description,
            @JsonProperty("is_active")
            @Schema(description = "Active flag", nullable = true)
            PatchField<Boolean> isActive
    ) {
        public UpdateCategoryRequest {
            name = PatchField.orOmitted(name);
            slug = PatchField.orOmitted(slug);
            parentId = PatchField.orOmitted(parentId);
            description = PatchField.orOmitted(description);
            isActive = PatchField.orOmitted(isActive);
        }

        public boolean hasAnyField() {
            return name.isPresent() || slug.isPresent() || parentId.isPresent()
                    || description.isPresent() || isActive.isPresent();
        }
    }

    public record CategoryResponse(
            UUID id,
            String name,
            String slug,
            @JsonProperty("parent_id")
            UUID parentId,
            String description,
            @JsonProperty("is_active")
            boolean isActive,
            @JsonProperty("created_at")
            String createdAt,
            @JsonProperty("updated_at")
            String updatedAt
    ) {
        public static CategoryResponse from(CategoryEntity entity) {
            return new CategoryResponse(
                    entity.getId(),
                    entity.getName(),
                    entity.getSlug(),
                    entity.getParentId(),
                    entity.getDescription(),
                    entity.isActive(),
                    TimeConfig.formatIst(entity.getCreatedAt()),
                    TimeConfig.formatIst(entity.getUpdatedAt())
            );
        }
    }

    public record CategoryListResponse(List<CategoryResponse> items) {
    }
}
