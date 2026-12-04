package com.example.retailx.data.auth;

import com.example.retailx.data.model.AuthModels.AuthTokenResponse;
import com.example.retailx.data.model.AuthModels.UserSummary;

public class InMemoryTokenStorage implements TokenStorage {

    private volatile String accessToken;
    private volatile String refreshToken;
    private volatile UserSummary user;

    @Override
    public synchronized void saveSession(AuthTokenResponse response) {
        if (response == null) {
            return;
        }
        this.accessToken = response.accessToken;
        this.refreshToken = response.refreshToken;
        if (response.user != null) {
            this.user = response.user;
        }
    }

    @Override
    public String getAccessToken() {
        return accessToken;
    }

    @Override
    public String getRefreshToken() {
        return refreshToken;
    }

    @Override
    public UserSummary getUser() {
        return user;
    }

    @Override
    public boolean isLoggedIn() {
        return accessToken != null && !accessToken.isEmpty()
                && refreshToken != null && !refreshToken.isEmpty();
    }

    @Override
    public synchronized void clearSession() {
        this.accessToken = null;
        this.refreshToken = null;
        this.user = null;
    }
}
