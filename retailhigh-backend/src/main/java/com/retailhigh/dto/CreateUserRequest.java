package com.retailhigh.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.retailhigh.entity.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateUserRequest(
        @NotBlank(message = "email is required")
        @Email(message = "email must be a valid email address")
        @Size(max = 254, message = "email must not exceed 254 characters")
        String email,

        @JsonProperty("full_name")
        @NotBlank(message = "full_name is required")
        @Size(max = 150, message = "full_name must not exceed 150 characters")
        String fullName,

        @NotBlank(message = "password is required")
        @Size(min = 10, max = 128, message = "password must be between 10 and 128 characters")
        String password,

        @NotNull(message = "role is required")
        UserRole role,

        @JsonProperty("store_id")
        UUID storeId
) {
}
