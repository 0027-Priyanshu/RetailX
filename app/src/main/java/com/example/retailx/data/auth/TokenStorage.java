package com.example.retailx.data.auth;

import com.example.retailx.data.model.AuthModels.AuthTokenResponse;
import com.example.retailx.data.model.AuthModels.UserSummary;

public interface TokenStorage {

    void saveSession(AuthTokenResponse response);

    String getAccessToken();

    String getRefreshToken();

    UserSummary getUser();

    boolean isLoggedIn();

    void clearSession();
}
