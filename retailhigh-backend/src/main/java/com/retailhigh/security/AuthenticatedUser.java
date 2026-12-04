package com.retailhigh.security;

import com.retailhigh.entity.UserRole;

import java.security.Principal;
import java.util.UUID;

public record AuthenticatedUser(
        UUID userId,
        String email,
        UserRole role,
        UUID storeId,
        long tokenVersion
) implements Principal {

    @Override
    public String getName() {
        return userId.toString();
    }
}
