package com.retailhigh.security;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

@Component
public class RefreshTokenGenerator {

    public static final String TOKEN_PREFIX = "refresh_";
    public static final int TOKEN_RANDOM_BYTES = 32;
    private static final int EXPECTED_BASE64URL_LENGTH = 43;

    private final SecureRandom secureRandom = new SecureRandom();
    private final Base64.Encoder urlEncoder = Base64.getUrlEncoder().withoutPadding();
    private final Base64.Decoder urlDecoder = Base64.getUrlDecoder();
    private final HexFormat hexFormat = HexFormat.of();

    public String generateRawToken() {
        byte[] randomBytes = new byte[TOKEN_RANDOM_BYTES];
        secureRandom.nextBytes(randomBytes);
        return TOKEN_PREFIX + urlEncoder.encodeToString(randomBytes);
    }

    public boolean isValidFormat(String rawToken) {
        if (rawToken == null || !rawToken.startsWith(TOKEN_PREFIX)) {
            return false;
        }
        String encoded = rawToken.substring(TOKEN_PREFIX.length());
        if (encoded.length() != EXPECTED_BASE64URL_LENGTH) {
            return false;
        }
        try {
            byte[] decoded = urlDecoder.decode(encoded);
            return decoded.length == TOKEN_RANDOM_BYTES;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public String sha256Hex(String rawToken) {
        Objects.requireNonNull(rawToken, "rawToken must not be null");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return hexFormat.formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", ex);
        }
    }
}
