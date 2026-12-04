package com.retailhigh.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "retailhigh.bootstrap-admin")
public class BootstrapAdminProperties {

    private final boolean enabled;
    private final String email;
    private final String name;
    private final String password;

    public BootstrapAdminProperties(
            boolean enabled,
            String email,
            String name,
            String password
    ) {
        this.enabled = enabled;
        this.email = email;
        this.name = name;
        this.password = password;

        if (enabled) {
            if (email == null || email.isBlank()
                    || name == null || name.isBlank()
                    || password == null || password.isBlank()) {
                throw new IllegalStateException(
                        "RETAILHIGH_BOOTSTRAP_ADMIN_EMAIL, RETAILHIGH_BOOTSTRAP_ADMIN_NAME, and "
                                + "RETAILHIGH_BOOTSTRAP_ADMIN_PASSWORD must all be non-blank when bootstrap admin is enabled"
                );
            }
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String getEmail() {
        return email;
    }

    public String getName() {
        return name;
    }

    public String getPassword() {
        return password;
    }

    @Override
    public String toString() {
        return "BootstrapAdminProperties{enabled=" + enabled + ", email='" + email + "', password=[REDACTED]}";
    }
}
