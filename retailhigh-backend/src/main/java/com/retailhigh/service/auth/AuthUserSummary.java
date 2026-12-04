package com.retailhigh.service.auth;

import com.retailhigh.entity.UserRole;

import java.util.UUID;

public record AuthUserSummary(
        UUID id,
        String email,
        String fullName,
        UserRole role,
        UUID storeId
) {
}
