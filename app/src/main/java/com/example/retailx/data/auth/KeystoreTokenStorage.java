package com.example.retailx.data.auth;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.example.retailx.data.model.AuthModels.AuthTokenResponse;
import com.example.retailx.data.model.AuthModels.UserSummary;
import com.google.gson.Gson;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class KeystoreTokenStorage implements TokenStorage {

    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "retailhigh_session_aes_key";
    private static final String PREFS_NAME = "retailhigh_auth_prefs";
    private static final String KEY_ACCESS_TOKEN = "enc_access_token";
    private static final String KEY_REFRESH_TOKEN = "enc_refresh_token";
    private static final String KEY_USER_JSON = "enc_user_summary";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;

    private final SharedPreferences prefs;
    private final Gson gson = new Gson();
    private final Object lock = new Object();

    public KeystoreTokenStorage(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    @Override
    public void saveSession(AuthTokenResponse response) {
        if (response == null) {
            return;
        }
        synchronized (lock) {
            SharedPreferences.Editor editor = prefs.edit();
            if (response.accessToken != null) {
                editor.putString(KEY_ACCESS_TOKEN, encrypt(response.accessToken));
            }
            if (response.refreshToken != null) {
                editor.putString(KEY_REFRESH_TOKEN, encrypt(response.refreshToken));
            }
            if (response.user != null) {
                editor.putString(KEY_USER_JSON, encrypt(gson.toJson(response.user)));
            }
            editor.apply();
        }
    }

    @Override
    public String getAccessToken() {
        synchronized (lock) {
            return decrypt(prefs.getString(KEY_ACCESS_TOKEN, null));
        }
    }

    @Override
    public String getRefreshToken() {
        synchronized (lock) {
            return decrypt(prefs.getString(KEY_REFRESH_TOKEN, null));
        }
    }

    @Override
    public UserSummary getUser() {
        synchronized (lock) {
            String json = decrypt(prefs.getString(KEY_USER_JSON, null));
            if (json == null || json.isEmpty()) {
                return null;
            }
            try {
                return gson.fromJson(json, UserSummary.class);
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    @Override
    public boolean isLoggedIn() {
        String access = getAccessToken();
        String refresh = getRefreshToken();
        return access != null && !access.isEmpty() && refresh != null && !refresh.isEmpty();
    }

    @Override
    public void clearSession() {
        synchronized (lock) {
            prefs.edit().clear().apply();
        }
    }

    private SecretKey getOrCreateSecretKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(ANDROID_KEYSTORE);
        keyStore.load(null);
        KeyStore.Entry entry = keyStore.getEntry(KEY_ALIAS, null);
        if (entry instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
        }
        KeyGenerator keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
        keyGenerator.init(spec);
        return keyGenerator.generateKey();
    }

    private String encrypt(String plaintext) {
        if (plaintext == null) {
            return null;
        }
        try {
            SecretKey key = getOrCreateSecretKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            ByteBuffer buffer = ByteBuffer.allocate(iv.length + encrypted.length);
            buffer.put(iv);
            buffer.put(encrypted);
            return Base64.encodeToString(buffer.array(), Base64.NO_WRAP);
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to encrypt session token with Android Keystore", ex);
        }
    }

    private String decrypt(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            return null;
        }
        try {
            byte[] combined = Base64.decode(encoded, Base64.NO_WRAP);
            if (combined.length <= GCM_IV_LENGTH) {
                clearSession();
                return null;
            }
            byte[] iv = new byte[GCM_IV_LENGTH];
            byte[] ciphertext = new byte[combined.length - GCM_IV_LENGTH];
            System.arraycopy(combined, 0, iv, 0, GCM_IV_LENGTH);
            System.arraycopy(combined, GCM_IV_LENGTH, ciphertext, 0, ciphertext.length);

            SecretKey key = getOrCreateSecretKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] decrypted = cipher.doFinal(ciphertext);
            return new String(decrypted, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            clearSession();
            return null;
        }
    }
}
