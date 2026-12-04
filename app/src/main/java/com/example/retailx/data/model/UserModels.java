package com.example.retailx.data.model;

import com.google.gson.annotations.SerializedName;

public final class UserModels {

    private UserModels() {
    }

    public static class CreateUserRequest {
        @SerializedName("email")
        public String email;

        @SerializedName("full_name")
        public String fullName;

        @SerializedName("password")
        public String password;

        @SerializedName("role")
        public String role;

        @SerializedName("store_id")
        public String storeId;
    }

    public static class UserResponse {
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

        @SerializedName("token_version")
        public long tokenVersion;

        @SerializedName("is_active")
        public boolean isActive;

        @SerializedName("created_at")
        public String createdAt;

        @SerializedName("updated_at")
        public String updatedAt;
    }

    public static class HealthResponse {
        @SerializedName("status")
        public String status;

        @SerializedName("timestamp")
        public String timestamp;
    }
}
