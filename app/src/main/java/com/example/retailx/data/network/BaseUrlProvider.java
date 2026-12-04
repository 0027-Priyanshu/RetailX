package com.example.retailx.data.network;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.retailx.BuildConfig;

public class BaseUrlProvider {

    private static final String PREFS_NAME = "retailhigh_network_prefs";
    private static final String KEY_BASE_URL = "debug_base_url";

    private final SharedPreferences prefs;

    public BaseUrlProvider(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public String getBaseUrl() {
        if (BuildConfig.DEBUG) {
            String override = prefs.getString(KEY_BASE_URL, null);
            if (override != null && !override.trim().isEmpty()) {
                return ensureTrailingSlash(override.trim());
            }
        }
        return ensureTrailingSlash(BuildConfig.API_BASE_URL);
    }

    public boolean setDebugBaseUrl(String rawUrl) {
        if (!BuildConfig.DEBUG) {
            return false;
        }
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            prefs.edit().remove(KEY_BASE_URL).apply();
            return true;
        }
        String normalized = ensureTrailingSlash(rawUrl.trim());
        if (!normalized.startsWith("http://") && !normalized.startsWith("https://")) {
            return false;
        }
        prefs.edit().putString(KEY_BASE_URL, normalized).apply();
        return true;
    }

    public static String ensureTrailingSlash(String url) {
        return url.endsWith("/") ? url : (url + "/");
    }
}
