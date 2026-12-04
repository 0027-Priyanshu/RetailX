package com.retailhigh.security;

import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Argon2PasswordHashingServiceTest {

    private static final Pattern PHC_ARGON2ID_PATTERN =
            Pattern.compile("^\\$argon2id\\$v=19\\$m=65536,t=3,p=1\\$[A-Za-z0-9+/]{22}\\$[A-Za-z0-9+/]{43}$");

    private final Argon2PasswordHashingService hashingService = new Argon2PasswordHashingService();

    @Test
    void hashesUsingStandardPhcArgon2idParametersWithUniqueRandomSalts() {
        String hash1 = hashingService.hash("RetailHigh@2026#Atta");
        String hash2 = hashingService.hash("RetailHigh@2026#Atta");

        assertThat(hash1).matches(PHC_ARGON2ID_PATTERN);
        assertThat(hash2).matches(PHC_ARGON2ID_PATTERN);
        assertThat(hash1).isNotEqualTo(hash2);

        assertThat(hashingService.matches("RetailHigh@2026#Atta", hash1)).isTrue();
        assertThat(hashingService.matches("RetailHigh@2026#Atta", hash2)).isTrue();
        assertThat(hashingService.matches("WrongPassword", hash1)).isFalse();
    }

    @Test
    void supportsUnicodePasswordsAndRejectsMalformedStoredHashesSafely() {
        String unicodePassword = "₹100-Chakki-Atta-पासवर्ड";
        String encoded = hashingService.hash(unicodePassword);

        assertThat(hashingService.matches(unicodePassword, encoded)).isTrue();
        assertThat(hashingService.matches(null, encoded)).isFalse();
        assertThat(hashingService.matches(unicodePassword, null)).isFalse();
        assertThat(hashingService.matches(unicodePassword, "")).isFalse();
        assertThat(hashingService.matches(unicodePassword, "$2a$10$notargon2")).isFalse();
        assertThat(hashingService.matches(unicodePassword, "$argon2id$v=99$m=65536,t=3,p=1$abc$def")).isFalse();
        assertThat(hashingService.matches(unicodePassword, "$argon2id$v=19$m=999999999,t=3,p=1$abc$def")).isFalse();
        assertThat(hashingService.matches(unicodePassword, "$argon2id$v=19$m=65536,t=3,p=1$!!!$***")).isFalse();
        assertThat(hashingService.matches(unicodePassword, "$argon2id$v=19$m=65536,t=3")).isFalse();

        assertThatThrownBy(() -> hashingService.hash(null))
                .isInstanceOf(NullPointerException.class);
    }
}
