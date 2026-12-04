package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.retailhigh.entity.UserRole;
import com.retailhigh.service.auth.AuthTokenResult;
import com.retailhigh.service.auth.AuthUserSummary;

import java.util.UUID;

public record AuthTokenResponse(
        @JsonProperty("access_token") String accessToken,
        @JsonProperty("refresh_token") String refreshToken,
        @JsonProperty("token_type") String tokenType,
        @JsonProperty("expires_in_seconds") long expiresInSeconds,
        UserSummaryDto user
) {
    public static AuthTokenResponse from(AuthTokenResult result) {
        return new AuthTokenResponse(
                result.accessToken(),
                result.refreshToken(),
                result.tokenType(),
                result.expiresInSeconds(),
                UserSummaryDto.from(result.user())
        );
    }

    public record UserSummaryDto(
            UUID id,
            String email,
            @JsonProperty("full_name") String fullName,
            UserRole role,
            @JsonProperty("store_id") UUID storeId
    ) {
        public static UserSummaryDto from(AuthUserSummary summary) {
            return new UserSummaryDto(
                    summary.id(),
                    summary.email(),
                    summary.fullName(),
                    summary.role(),
                    summary.storeId()
            );
        }
    }
}
