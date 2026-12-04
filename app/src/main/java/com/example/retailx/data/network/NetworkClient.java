package com.example.retailx.data.network;

import com.example.retailx.data.auth.SessionManager;
import com.example.retailx.data.auth.TokenStorage;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class NetworkClient {

    private final TokenStorage tokenStorage;
    private final SessionManager sessionManager;
    private final BaseUrlProvider baseUrlProvider;
    private final Gson gson;
    private volatile String cachedBaseUrl;
    private volatile RetailhighApi cachedApi;

    public NetworkClient(
            TokenStorage tokenStorage,
            SessionManager sessionManager,
            BaseUrlProvider baseUrlProvider
    ) {
        this.tokenStorage = tokenStorage;
        this.sessionManager = sessionManager;
        this.baseUrlProvider = baseUrlProvider;
        this.gson = createGson();
    }

    public RetailhighApi getApi() {
        String currentUrl = baseUrlProvider.getBaseUrl();
        if (cachedApi == null || !currentUrl.equals(cachedBaseUrl)) {
            synchronized (this) {
                if (cachedApi == null || !currentUrl.equals(cachedBaseUrl)) {
                    cachedApi = buildApi(currentUrl, tokenStorage, sessionManager, gson);
                    cachedBaseUrl = currentUrl;
                }
            }
        }
        return cachedApi;
    }

    public synchronized void resetClient() {
        cachedApi = null;
        cachedBaseUrl = null;
    }

    public static Gson createGson() {
        return new GsonBuilder().create();
    }

    public static RetailhighApi buildApi(
            String baseUrl,
            TokenStorage tokenStorage,
            SessionManager sessionManager,
            Gson gson
    ) {
        String normalizedUrl = BaseUrlProvider.ensureTrailingSlash(baseUrl);

        // Separate refresh client without TokenAuthenticator to prevent recursive auth loops
        OkHttpClient refreshHttpClient = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build();

        RetailhighApi refreshOnlyApi = new Retrofit.Builder()
                .baseUrl(normalizedUrl)
                .client(refreshHttpClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
                .create(RetailhighApi.class);

        OkHttpClient mainHttpClient = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .addInterceptor(new AuthHeaderInterceptor(tokenStorage))
                .authenticator(new TokenAuthenticator(tokenStorage, refreshOnlyApi, sessionManager))
                .build();

        return new Retrofit.Builder()
                .baseUrl(normalizedUrl)
                .client(mainHttpClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
                .create(RetailhighApi.class);
    }
}
