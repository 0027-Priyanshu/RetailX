package com.example.retailx.data.network;

import androidx.annotation.NonNull;

import com.example.retailx.data.auth.TokenStorage;

import java.io.IOException;

import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

public class AuthHeaderInterceptor implements Interceptor {

    private final TokenStorage tokenStorage;

    public AuthHeaderInterceptor(TokenStorage tokenStorage) {
        this.tokenStorage = tokenStorage;
    }

    @NonNull
    @Override
    public Response intercept(@NonNull Chain chain) throws IOException {
        Request original = chain.request();
        String path = original.url().encodedPath();
        if (path.endsWith("/api/v1/auth/login") || path.endsWith("/api/v1/auth/refresh")) {
            return chain.proceed(original);
        }

        if (original.header("Authorization") != null) {
            return chain.proceed(original);
        }

        String accessToken = tokenStorage.getAccessToken();
        if (accessToken == null || accessToken.isEmpty()) {
            return chain.proceed(original);
        }

        Request authorized = original.newBuilder()
                .header("Authorization", "Bearer " + accessToken)
                .build();
        return chain.proceed(authorized);
    }
}
