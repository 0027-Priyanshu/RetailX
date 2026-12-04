package com.retailhigh.service.auth;

import com.retailhigh.entity.UserRole;

import java.time.Instant;
import java.util.UUID;

public record AccessTokenClaims(
        UUID userId,
        UUID jti,
        UserRole role,
        UUID storeId,
        long tokenVersion,
        Instant issuedAt,
        Instant expiresAt
) {
}
