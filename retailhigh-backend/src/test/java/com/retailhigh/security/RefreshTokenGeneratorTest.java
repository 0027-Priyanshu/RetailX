package com.retailhigh.security;

import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class RefreshTokenGeneratorTest {

    private static final Pattern REFRESH_TOKEN_PATTERN =
            Pattern.compile("^refresh_[A-Za-z0-9_-]{43}$");

    private final RefreshTokenGenerator generator = new RefreshTokenGenerator();

    @Test
    void generates32ByteBase64UrlTokenWithPrefixAndSha256HexHash() {
        String raw1 = generator.generateRawToken();
        String raw2 = generator.generateRawToken();

        assertThat(raw1).matches(REFRESH_TOKEN_PATTERN);
        assertThat(raw2).matches(REFRESH_TOKEN_PATTERN);
        assertThat(raw1).isNotEqualTo(raw2);
        assertThat(generator.isValidFormat(raw1)).isTrue();

        byte[] decoded = Base64.getUrlDecoder().decode(raw1.substring("refresh_".length()));
        assertThat(decoded).hasSize(32);

        String hash = generator.sha256Hex(raw1);
        assertThat(hash).matches("^[0-9a-f]{64}$");
        assertThat(generator.sha256Hex(raw1)).isEqualTo(hash);
        assertThat(generator.sha256Hex(raw2)).isNotEqualTo(hash);
    }

    @Test
    void rejectsInvalidRefreshTokenFormats() {
        assertThat(generator.isValidFormat(null)).isFalse();
        assertThat(generator.isValidFormat("")).isFalse();
        assertThat(generator.isValidFormat("bearer_abc")).isFalse();
        assertThat(generator.isValidFormat("refresh_short")).isFalse();
        assertThat(generator.isValidFormat("refresh_" + "a".repeat(42) + "=")).isFalse();
        assertThat(generator.isValidFormat("refresh_" + "+".repeat(43))).isFalse();
    }
}
