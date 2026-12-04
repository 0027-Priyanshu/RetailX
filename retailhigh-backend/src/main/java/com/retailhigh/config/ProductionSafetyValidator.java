package com.retailhigh.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("prod")
public class ProductionSafetyValidator {

    public ProductionSafetyValidator(
            @Value("${spring.datasource.url:}") String datasourceUrl,
            @Value("${spring.datasource.username:}") String datasourceUsername,
            @Value("${spring.datasource.password:}") String datasourcePassword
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
    }
}
