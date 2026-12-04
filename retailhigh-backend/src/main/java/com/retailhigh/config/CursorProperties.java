package com.retailhigh.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.Arrays;
import java.util.Base64;

@ConfigurationProperties(prefix = "retailhigh.cursor")
public class CursorProperties {

    private static final int MIN_SECRET_BYTES = 32;

    private final long ttlSeconds;
    private final SecretKey signingKey;

    public CursorProperties(String hmacSecret, Long ttlSeconds) {
        this.ttlSeconds = ttlSeconds != null ? ttlSeconds : 3600L;
        if (this.ttlSeconds <= 0) {
            throw new IllegalStateException("retailhigh.cursor.ttl-seconds must be positive");
        }
        this.signingKey = validateAndBuildSigningKey(hmacSecret);
    }

    public static SecretKey validateAndBuildSigningKey(String hmacSecret) {
        if (hmacSecret == null || hmacSecret.isBlank()) {
            throw new IllegalStateException(
                    "retailhigh.cursor.hmac-secret (CURSOR_HMAC_SECRET) must be configured as a Base64 or Base64URL encoded key of at least 256 bits"
            );
        }
        if (!hmacSecret.equals(hmacSecret.trim())) {
            throw new IllegalStateException("CURSOR_HMAC_SECRET must not contain leading or trailing whitespace");
        }
        byte[] decoded = decodeStrictBase64(hmacSecret);
        try {
            if (decoded.length < MIN_SECRET_BYTES) {
                throw new IllegalStateException(
                        "retailhigh.cursor.hmac-secret must decode to at least 256 bits (32 bytes); got "
                                + (decoded.length * 8) + " bits"
                );
            }
            if (isAllSameByte(decoded)) {
                throw new IllegalStateException("CURSOR_HMAC_SECRET key material is degenerate (all bytes identical)");
            }
            return new SecretKeySpec(decoded, "HmacSHA256");
        } finally {
            Arrays.fill(decoded, (byte) 0);
        }
    }

    public long getTtlSeconds() {
        return ttlSeconds;
    }

    public SecretKey signingKey() {
        return signingKey;
    }

    private static byte[] decodeStrictBase64(String value) {
        try {
            if (value.indexOf('+') >= 0 || value.indexOf('/') >= 0) {
                return Base64.getDecoder().decode(value);
            }
            if (value.indexOf('-') >= 0 || value.indexOf('_') >= 0) {
                return Base64.getUrlDecoder().decode(value);
            }
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(
                    "retailhigh.cursor.hmac-secret must be valid Base64 or Base64URL encoded key material (plain-text passphrases are not allowed)",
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

    @Override
    public String toString() {
        return "CursorProperties{ttlSeconds=" + ttlSeconds + ", signingKey=[REDACTED]}";
    }
}
