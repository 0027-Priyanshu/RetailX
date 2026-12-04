package com.example.retailx.data.network;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.retailx.data.auth.SessionManager;
import com.example.retailx.data.auth.TokenStorage;
import com.example.retailx.data.model.AuthModels.AuthTokenResponse;
import com.example.retailx.data.model.AuthModels.RefreshRequest;

import java.io.IOException;

import okhttp3.Authenticator;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.Route;

public class TokenAuthenticator implements Authenticator {

    private static final int MAX_ATTEMPTS = 2;

    private final TokenStorage tokenStorage;
    private final RetailhighApi refreshOnlyApi;
    private final SessionManager sessionManager;
    private final Object refreshLock = new Object();

    public TokenAuthenticator(
            TokenStorage tokenStorage,
            RetailhighApi refreshOnlyApi,
            SessionManager sessionManager
    ) {
        this.tokenStorage = tokenStorage;
        this.refreshOnlyApi = refreshOnlyApi;
        this.sessionManager = sessionManager;
    }

    @Nullable
    @Override
    public Request authenticate(@Nullable Route route, @NonNull Response response) throws IOException {
        String path = response.request().url().encodedPath();
        if (path.endsWith("/api/v1/auth/login")
                || path.endsWith("/api/v1/auth/refresh")
                || path.endsWith("/api/v1/auth/logout")) {
            return null;
        }

        if (responseCount(response) >= MAX_ATTEMPTS) {
            return null;
        }

        String sentAuthHeader = response.request().header("Authorization");
        boolean idempotent = isSafeIdempotentMethod(response.request().method());

        synchronized (refreshLock) {
            String latestAccess = tokenStorage.getAccessToken();
            if (latestAccess != null && !latestAccess.isEmpty()) {
                String latestHeader = "Bearer " + latestAccess;
                if (sentAuthHeader != null && !latestHeader.equals(sentAuthHeader)) {
                    // Another in-flight call already rotated the token.
                    return idempotent
                            ? response.request().newBuilder().header("Authorization", latestHeader).build()
                            : null;
                }
            }

            String refreshToken = tokenStorage.getRefreshToken();
            if (refreshToken == null || refreshToken.isEmpty()) {
                handleExpiredSession("INVALID_REFRESH_TOKEN", "Your session has expired. Please sign in again.");
                return null;
            }

            retrofit2.Response<AuthTokenResponse> refreshResponse;
            try {
                refreshResponse = refreshOnlyApi.refresh(new RefreshRequest(refreshToken)).execute();
            } catch (IOException ex) {
                return null;
            }

            if (refreshResponse.isSuccessful() && refreshResponse.body() != null
                    && refreshResponse.body().accessToken != null
                    && refreshResponse.body().refreshToken != null) {
                tokenStorage.saveSession(refreshResponse.body());
                if (!idempotent) {
                    // Refresh succeeded, but avoid blindly replaying non-idempotent POST/PATCH requests.
                    return null;
                }
                return response.request().newBuilder()
                        .header("Authorization", "Bearer " + refreshResponse.body().accessToken)
                        .build();
            }

            ApiErrorParser.ParsedError parsed = ApiErrorParser.parse(refreshResponse);
            handleExpiredSession(parsed.errorCode, parsed.displayMessage);
            return null;
        }
    }

    private void handleExpiredSession(String errorCode, String message) {
        tokenStorage.clearSession();
        if (sessionManager != null) {
            sessionManager.notifySessionExpired(errorCode, message);
        }
    }

    private static int responseCount(Response response) {
        int result = 1;
        Response prior = response.priorResponse();
        while (prior != null) {
            result++;
            prior = prior.priorResponse();
        }
        return result;
    }

    public static boolean isSafeIdempotentMethod(String method) {
        return "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method);
    }
}
