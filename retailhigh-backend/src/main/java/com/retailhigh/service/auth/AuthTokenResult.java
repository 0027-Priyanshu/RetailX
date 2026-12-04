package com.retailhigh.service.auth;

public record AuthTokenResult(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresInSeconds,
        AuthUserSummary user
) {
    public static final String BEARER_TOKEN_TYPE = "Bearer";
}
