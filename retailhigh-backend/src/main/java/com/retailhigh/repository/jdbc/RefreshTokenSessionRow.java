package com.retailhigh.repository.jdbc;

import com.retailhigh.entity.UserRole;

import java.time.Instant;
import java.util.UUID;

public record RefreshTokenSessionRow(
        UUID id,
        UUID userId,
        UUID familyId,
        UUID jti,
        Instant expiresAt,
        Instant revokedAt,
        String revocationReason,
        boolean expired,
        String email,
        String fullName,
        UserRole role,
        UUID storeId,
        long tokenVersion,
        boolean userActive
) {
}
