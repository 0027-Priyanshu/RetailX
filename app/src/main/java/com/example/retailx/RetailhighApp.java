package com.example.retailx;

import android.app.Application;

import androidx.appcompat.app.AppCompatDelegate;

import com.example.retailx.data.auth.KeystoreTokenStorage;
import com.example.retailx.data.auth.SessionManager;
import com.example.retailx.data.auth.TokenStorage;
import com.example.retailx.data.network.BaseUrlProvider;
import com.example.retailx.data.network.NetworkClient;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class RetailhighApp extends Application {

    private TokenStorage tokenStorage;
    private SessionManager sessionManager;
    private BaseUrlProvider baseUrlProvider;
    private NetworkClient networkClient;
    private final ExecutorService ioExecutor = Executors.newFixedThreadPool(4);

    @Override
    public void onCreate() {
        super.onCreate();
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        tokenStorage = new KeystoreTokenStorage(this);
        sessionManager = new SessionManager();
        baseUrlProvider = new BaseUrlProvider(this);
        networkClient = new NetworkClient(tokenStorage, sessionManager, baseUrlProvider);
    }

    public TokenStorage getTokenStorage() {
        return tokenStorage;
    }

    public SessionManager getSessionManager() {
        return sessionManager;
    }

    public BaseUrlProvider getBaseUrlProvider() {
        return baseUrlProvider;
    }

    public NetworkClient getNetworkClient() {
        return networkClient;
    }

    public ExecutorService getIoExecutor() {
        return ioExecutor;
    }
}
