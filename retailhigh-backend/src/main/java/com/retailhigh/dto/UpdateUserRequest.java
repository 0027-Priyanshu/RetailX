package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.retailhigh.common.PatchField;
import com.retailhigh.entity.UserRole;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@Schema(description = "Partial user update payload (ADMIN only)")
public record UpdateUserRequest(
        @JsonProperty("full_name")
        @Schema(description = "Updated full name", example = "Anita Sharma", nullable = true)
        PatchField<String> fullName,

        @Schema(description = "Updated role (ADMIN, STORE_MANAGER, STAFF, CUSTOMER)", implementation = UserRole.class, nullable = true)
        PatchField<UserRole> role,

        @JsonProperty("store_id")
        @Schema(description = "Assigned store UUID (required for STORE_MANAGER/STAFF; null for ADMIN/CUSTOMER)", format = "uuid", nullable = true)
        PatchField<UUID> storeId,

        @JsonProperty("is_active")
        @Schema(description = "Active flag (false revokes tokens)", example = "true", nullable = true)
        PatchField<Boolean> isActive
) {
    public UpdateUserRequest {
        fullName = PatchField.orOmitted(fullName);
        role = PatchField.orOmitted(role);
        storeId = PatchField.orOmitted(storeId);
        isActive = PatchField.orOmitted(isActive);
    }

    public boolean hasAnyField() {
        return fullName.isPresent() || role.isPresent() || storeId.isPresent() || isActive.isPresent();
    }
}
