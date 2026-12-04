package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.retailhigh.config.TimeConfig;
import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;

import java.util.UUID;

public record UserResponse(
        UUID id,
        String email,
        @JsonProperty("full_name") String fullName,
        UserRole role,
        @JsonProperty("store_id") UUID storeId,
        @JsonProperty("token_version") long tokenVersion,
        @JsonProperty("is_active") boolean isActive,
        @JsonProperty("created_at") String createdAt,
        @JsonProperty("updated_at") String updatedAt
) {
    public static UserResponse from(UserEntity entity) {
        return new UserResponse(
                entity.getId(),
                entity.getEmail(),
                entity.getFullName(),
                entity.getRole(),
                entity.getStoreId(),
                entity.getTokenVersion(),
                entity.isActive(),
                TimeConfig.formatIst(entity.getCreatedAt()),
                TimeConfig.formatIst(entity.getUpdatedAt())
        );
    }
}
