package com.retailhigh.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.util.Arrays;

@Component
@Profile("prod")
public class ProductionSafetyValidator {

    public ProductionSafetyValidator(
            @Value("${spring.datasource.url:}") String datasourceUrl,
            @Value("${spring.datasource.username:}") String datasourceUsername,
            @Value("${spring.datasource.password:}") String datasourcePassword,
            BootstrapAdminProperties bootstrapAdminProperties,
            JwtProperties jwtProperties,
            CursorProperties cursorProperties
    ) {
        if (datasourceUrl == null || datasourceUrl.isBlank()) {
            throw new IllegalStateException("RETAILHIGH_DB_URL (spring.datasource.url) must be configured in prod profile");
        }
        if (datasourceUsername == null || datasourceUsername.isBlank()) {
            throw new IllegalStateException("RETAILHIGH_DB_USERNAME (spring.datasource.username) must be configured in prod profile");
        }
        if (datasourcePassword == null || datasourcePassword.isBlank()) {
            throw new IllegalStateException("RETAILHIGH_DB_PASSWORD (spring.datasource.password) must be configured in prod profile");
        }
        if (bootstrapAdminProperties == null || bootstrapAdminProperties.isEnabled()) {
            throw new IllegalStateException(
                    "RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED (retailhigh.bootstrap-admin.enabled) must be false in prod profile"
            );
        }
        if (jwtProperties == null || jwtProperties.signingKey() == null) {
            throw new IllegalStateException("JWT_HMAC_SECRET (retailhigh.jwt.hmac-secret) must be configured in prod profile");
        }
        if (cursorProperties == null || cursorProperties.signingKey() == null) {
            throw new IllegalStateException("CURSOR_HMAC_SECRET (retailhigh.cursor.hmac-secret) must be configured in prod profile");
        }

        byte[] jwtKeyBytes = jwtProperties.signingKey().getEncoded();
        byte[] cursorKeyBytes = cursorProperties.signingKey().getEncoded();
        try {
            if (jwtKeyBytes == null || jwtKeyBytes.length < 32) {
                throw new IllegalStateException("JWT_HMAC_SECRET must decode to at least 256 bits (32 bytes) in prod profile");
            }
            if (cursorKeyBytes == null || cursorKeyBytes.length < 32) {
                throw new IllegalStateException("CURSOR_HMAC_SECRET must decode to at least 256 bits (32 bytes) in prod profile");
            }
            if (MessageDigest.isEqual(jwtKeyBytes, cursorKeyBytes)) {
                throw new IllegalStateException(
                        "JWT_HMAC_SECRET and CURSOR_HMAC_SECRET must decode to distinct key material in prod profile"
                );
            }
        } finally {
            if (jwtKeyBytes != null) {
                Arrays.fill(jwtKeyBytes, (byte) 0);
            }
            if (cursorKeyBytes != null) {
                Arrays.fill(cursorKeyBytes, (byte) 0);
            }
        }
    }
}
