package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record LogoutRequest(
        @JsonProperty("refresh_token")
        String refreshToken,

        @JsonProperty("all_sessions")
        Boolean allSessions
) {
    public boolean isAllSessions() {
        return Boolean.TRUE.equals(allSessions);
    }
}
