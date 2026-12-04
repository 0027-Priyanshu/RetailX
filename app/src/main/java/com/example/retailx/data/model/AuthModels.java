package com.example.retailx.data.model;

import com.google.gson.annotations.SerializedName;

public final class AuthModels {

    private AuthModels() {
    }

    public static class LoginRequest {
        @SerializedName("email")
        public final String email;

        @SerializedName("password")
        public final String password;

        public LoginRequest(String email, String password) {
            this.email = email;
            this.password = password;
        }
    }

    public static class RefreshRequest {
        @SerializedName("refresh_token")
        public final String refreshToken;

        public RefreshRequest(String refreshToken) {
            this.refreshToken = refreshToken;
        }
    }

    public static class LogoutRequest {
        @SerializedName("refresh_token")
        public final String refreshToken;

        @SerializedName("all_sessions")
        public final boolean allSessions;

        public LogoutRequest(String refreshToken, boolean allSessions) {
            this.refreshToken = refreshToken;
            this.allSessions = allSessions;
        }
    }

    public static class AuthTokenResponse {
        @SerializedName("access_token")
        public String accessToken;

        @SerializedName("refresh_token")
        public String refreshToken;

        @SerializedName("token_type")
        public String tokenType;

        @SerializedName("expires_in_seconds")
        public long expiresInSeconds;

        @SerializedName("user")
        public UserSummary user;
    }

    public static class UserSummary {
        @SerializedName("id")
        public String id;

        @SerializedName("email")
        public String email;

        @SerializedName("full_name")
        public String fullName;

        @SerializedName("role")
        public String role;

        @SerializedName("store_id")
        public String storeId;
    }
}
