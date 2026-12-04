package com.retailhigh.config;

import io.jsonwebtoken.security.Keys;
import org.springframework.boot.context.properties.ConfigurationProperties;

import javax.crypto.SecretKey;
import java.util.Arrays;
import java.util.Base64;

@ConfigurationProperties(prefix = "retailhigh.jwt")
public class JwtProperties {

    private static final int MIN_SECRET_BYTES = 32;

    private final String issuer;
    private final long accessTtlSeconds;
    private final long refreshTtlDays;
    private final SecretKey signingKey;

    public JwtProperties(
            String hmacSecret,
            long accessTtlSeconds,
            long refreshTtlDays,
            String issuer
    ) {
        if (accessTtlSeconds <= 0) {
            throw new IllegalStateException("retailhigh.jwt.access-ttl-seconds must be positive");
        }
        if (refreshTtlDays <= 0) {
            throw new IllegalStateException("retailhigh.jwt.refresh-ttl-days must be positive");
        }
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalStateException("retailhigh.jwt.issuer must not be blank");
        }
        this.issuer = issuer.trim();
        this.accessTtlSeconds = accessTtlSeconds;
        this.refreshTtlDays = refreshTtlDays;
        this.signingKey = validateAndBuildSigningKey(hmacSecret);
    }

    public static SecretKey validateAndBuildSigningKey(String hmacSecret) {
        if (hmacSecret == null || hmacSecret.isBlank()) {
            throw new IllegalStateException(
                    "JWT_HMAC_SECRET is missing or blank; provide at least 256 bits of Base64 or Base64URL key material"
            );
        }
        if (!hmacSecret.equals(hmacSecret.trim())) {
            throw new IllegalStateException("JWT_HMAC_SECRET must not contain leading or trailing whitespace");
        }

        byte[] decoded = decodeBase64OrBase64Url(hmacSecret);
        try {
            if (decoded.length < MIN_SECRET_BYTES) {
                throw new IllegalStateException(
                        "JWT_HMAC_SECRET must decode to at least 32 bytes (256 bits) for HS256, got " + decoded.length + " bytes"
                );
            }
            if (isAllSameByte(decoded)) {
                throw new IllegalStateException("JWT_HMAC_SECRET key material is degenerate (all bytes identical)");
            }
            return Keys.hmacShaKeyFor(decoded);
        } finally {
            Arrays.fill(decoded, (byte) 0);
        }
    }

    private static byte[] decodeBase64OrBase64Url(String secret) {
        try {
            if (secret.indexOf('+') >= 0 || secret.indexOf('/') >= 0) {
                return Base64.getDecoder().decode(secret);
            }
            if (secret.indexOf('-') >= 0 || secret.indexOf('_') >= 0) {
                return Base64.getUrlDecoder().decode(secret);
            }
            return Base64.getDecoder().decode(secret);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(
                    "JWT_HMAC_SECRET must be valid standard Base64 or Base64URL encoded key material (plain-text passphrases are not allowed)",
                    ex
            );
        }
    }

    private static boolean isAllSameByte(byte[] bytes) {
        byte first = bytes[0];
        for (int i = 1; i < bytes.length; i++) {
            if (bytes[i] != first) {
                return false;
            }
        }
        return true;
    }

    public SecretKey signingKey() {
        return signingKey;
    }

    public long getAccessTtlSeconds() {
        return accessTtlSeconds;
    }

    public long getRefreshTtlDays() {
        return refreshTtlDays;
    }

    public String getIssuer() {
        return issuer;
    }

    @Override
    public String toString() {
        return "JwtProperties{issuer='" + issuer + "', accessTtlSeconds=" + accessTtlSeconds
                + ", refreshTtlDays=" + refreshTtlDays + ", signingKey=[REDACTED]}";
    }
}
