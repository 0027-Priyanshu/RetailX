package com.retailhigh.security;

import com.retailhigh.entity.UserRole;
import com.retailhigh.service.auth.AccessTokenClaims;

import java.util.UUID;

public interface JwtService {

    String issueAccessToken(UUID userId, UserRole role, UUID storeId, long tokenVersion);

    AccessTokenClaims parseAndValidateAccessToken(String token);
}
