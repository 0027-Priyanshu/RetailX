package com.retailhigh.service.auth;

import java.util.UUID;

public interface AuthService {

    AuthTokenResult login(String email, String rawPassword);

    RefreshResult rotateRefreshToken(String rawRefreshToken);

    void logout(String rawRefreshToken);

    void logoutAllSessions(UUID userId);
}
