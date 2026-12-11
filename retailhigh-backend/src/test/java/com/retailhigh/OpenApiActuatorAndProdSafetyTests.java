package com.retailhigh;

import com.retailhigh.config.BootstrapAdminProperties;
import com.retailhigh.config.CursorProperties;
import com.retailhigh.config.JwtProperties;
import com.retailhigh.config.ProductionSafetyValidator;
import com.retailhigh.service.auth.AdminBootstrapRunner;
import com.retailhigh.service.dev.DevSampleDataRunner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OpenApiActuatorAndProdSafetyTests {

    @Autowired
    private RestTestClient restTestClient;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private Environment testEnvironment;

    @Test
    void openApiSpecExposesAllEndpointsSecuritySchemeAndUnwrappedPatchSchemas() {
        byte[] body = restTestClient.get()
                .uri("/v3/api-docs")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .returnResult()
                .getResponseBody();

        JsonNode root = jsonMapper.readTree(body);
        assertThat(root.get("openapi").asString()).startsWith("3.");
        assertThat(root.get("info").get("title").asString()).isEqualTo("Retailhigh Backend API");

        JsonNode paths = root.get("paths");
        assertThat(paths.has("/api/v1/health")).isTrue();
        assertThat(paths.has("/api/v1/auth/login")).isTrue();
        assertThat(paths.has("/api/v1/auth/refresh")).isTrue();
        assertThat(paths.has("/api/v1/auth/logout")).isTrue();
        assertThat(paths.has("/api/v1/admin/users")).isTrue();
        assertThat(paths.has("/api/v1/admin/search-sync-jobs")).isTrue();
        assertThat(paths.has("/api/v1/brands")).isTrue();
        assertThat(paths.has("/api/v1/categories")).isTrue();
        assertThat(paths.has("/api/v1/products")).isTrue();
        assertThat(paths.has("/api/v1/products/{productId}")).isTrue();
        assertThat(paths.has("/api/v1/inventory")).isTrue();
        assertThat(paths.has("/api/v1/inventory/{inventoryId}")).isTrue();
        assertThat(paths.has("/api/v1/stores")).isTrue();
        assertThat(paths.has("/api/v1/stores/{storeId}")).isTrue();

        JsonNode securitySchemes = root.get("components").get("securitySchemes");
        assertThat(securitySchemes.has("bearerAuth")).isTrue();

        JsonNode patchInvProps = root.get("components").get("schemas").get("PatchInventoryRequest").get("properties");
        assertThat(patchInvProps.get("quantity_delta").get("type").isArray()).isTrue();
        assertThat(patchInvProps.get("quantity_delta").get("type").toString()).contains("integer", "null");
        assertThat(patchInvProps.get("expiry_date").get("type").isArray()).isTrue();
        assertThat(patchInvProps.get("expiry_date").get("type").toString()).contains("string", "null");

        JsonNode updateProdProps = root.get("components").get("schemas").get("UpdateProductRequest").get("properties");
        assertThat(updateProdProps.get("mrp_paise").get("type").toString()).contains("integer", "null");
        assertThat(updateProdProps.get("pack_size").get("type").toString()).contains("number", "null");
        assertThat(updateProdProps.get("is_active").get("type").toString()).contains("boolean", "null");

        JsonNode updateBrandProps = root.get("components").get("schemas").get("UpdateBrandRequest").get("properties");
        assertThat(updateBrandProps.get("is_active").get("type").toString()).contains("boolean", "null");

        JsonNode updateCategoryProps = root.get("components").get("schemas").get("UpdateCategoryRequest").get("properties");
        assertThat(updateCategoryProps.get("parent_id").get("type").toString()).contains("string", "null");
        assertThat(updateCategoryProps.get("parent_id").get("format").asString()).isEqualTo("uuid");
        assertThat(updateCategoryProps.get("is_active").get("type").toString()).contains("boolean", "null");

        JsonNode updateStoreProps = root.get("components").get("schemas").get("UpdateStoreRequest").get("properties");
        assertThat(updateStoreProps.get("name").get("type").toString()).contains("string", "null");
        assertThat(updateStoreProps.get("is_active").get("type").toString()).contains("boolean", "null");
    }

    @Test
    void swaggerUiAndHealthEndpointsRespondSuccessfully() {
        restTestClient.get()
                .uri("/swagger-ui/index.html")
                .exchange()
                .expectStatus().isOk();

        byte[] healthBody = restTestClient.get()
                .uri("/api/v1/health")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .returnResult()
                .getResponseBody();
        assertThat(jsonMapper.readTree(healthBody).get("status").asString()).isEqualTo("UP");

        byte[] actuatorBody = restTestClient.get()
                .uri("/actuator/health")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .returnResult()
                .getResponseBody();
        assertThat(jsonMapper.readTree(actuatorBody).get("status").asString()).isEqualTo("UP");
    }

    @Test
    void productionSafetyValidatorEnforcesCredentialsBootstrapDisabledAndDistinctDecodedSecrets() {
        byte[] secretBytesA = new byte[32];
        byte[] secretBytesB = new byte[32];
        for (int i = 0; i < 32; i++) {
            secretBytesA[i] = (byte) (0xF0 + (i % 16));
            secretBytesB[i] = (byte) (0x10 + i);
        }
        String jwtSecretStd = Base64.getEncoder().encodeToString(secretBytesA);
        String jwtSecretUrlAlias = Base64.getUrlEncoder().withoutPadding().encodeToString(secretBytesA);
        String distinctCursorSecret = Base64.getEncoder().encodeToString(secretBytesB);
        assertThat(jwtSecretUrlAlias).isNotEqualTo(jwtSecretStd);

        BootstrapAdminProperties disabledBootstrap = new BootstrapAdminProperties(false, "", "", "");
        JwtProperties jwtPropsA = new JwtProperties(jwtSecretStd, 900L, 7L, "retailhigh");
        CursorProperties cursorPropsDistinct = new CursorProperties(distinctCursorSecret, 3600L);

        assertThatThrownBy(() -> new ProductionSafetyValidator(
                "", "user", "secret", disabledBootstrap, jwtPropsA, cursorPropsDistinct
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RETAILHIGH_DB_URL");

        assertThatThrownBy(() -> new ProductionSafetyValidator(
                "jdbc:postgresql://db:5432/retailhigh", " ", "secret", disabledBootstrap, jwtPropsA, cursorPropsDistinct
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RETAILHIGH_DB_USERNAME");

        assertThatThrownBy(() -> new ProductionSafetyValidator(
                "jdbc:postgresql://db:5432/retailhigh", "user", "", disabledBootstrap, jwtPropsA, cursorPropsDistinct
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RETAILHIGH_DB_PASSWORD");

        BootstrapAdminProperties enabledBootstrap = new BootstrapAdminProperties(
                true, "admin@retailhigh.test", "Admin", "StrongPass#2026!"
        );
        assertThatThrownBy(() -> new ProductionSafetyValidator(
                "jdbc:postgresql://db:5432/retailhigh", "retailhigh_app", "strong-password",
                enabledBootstrap, jwtPropsA, cursorPropsDistinct
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED")
                .hasMessageNotContaining("StrongPass#2026!");

        // Identical Base64 string must be rejected without leaking secret value
        CursorProperties cursorSameString = new CursorProperties(jwtSecretStd, 3600L);
        assertThatThrownBy(() -> new ProductionSafetyValidator(
                "jdbc:postgresql://db:5432/retailhigh", "retailhigh_app", "strong-password",
                disabledBootstrap, jwtPropsA, cursorSameString
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("distinct")
                .hasMessageNotContaining(jwtSecretStd);

        // Differently formatted Base64URL string decoding to identical bytes must also be rejected
        CursorProperties cursorSameDecodedBytes = new CursorProperties(jwtSecretUrlAlias, 3600L);
        assertThatThrownBy(() -> new ProductionSafetyValidator(
                "jdbc:postgresql://db:5432/retailhigh", "retailhigh_app", "strong-password",
                disabledBootstrap, jwtPropsA, cursorSameDecodedBytes
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("distinct")
                .hasMessageNotContaining(jwtSecretStd)
                .hasMessageNotContaining(jwtSecretUrlAlias);

        // Existing >= 256-bit strength validation remains enforced
        String shortSecret = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> new JwtProperties(shortSecret, 900L, 7L, "retailhigh"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> new CursorProperties(shortSecret, 3600L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("256 bits");

        ProductionSafetyValidator valid = new ProductionSafetyValidator(
                "jdbc:postgresql://db:5432/retailhigh", "retailhigh_app", "strong-password",
                disabledBootstrap, jwtPropsA, cursorPropsDistinct
        );
        assertThat(valid).isNotNull();
    }

    @Test
    void prodProfileExcludesAdminBootstrapRunnerAndBlocksUnsafeEnvironmentOverrides() {
        String testDbUrl = testEnvironment.getRequiredProperty("spring.datasource.url");
        assertThat(testDbUrl).contains("retailhigh_test");
        String testDbUser = testEnvironment.getRequiredProperty("spring.datasource.username");
        String testDbPassword = testEnvironment.getProperty("spring.datasource.password", "");
        String effectivePassword = testDbPassword.isBlank() ? "test-nonblank-prod-pw" : testDbPassword;

        byte[] rawJwt = new byte[32];
        byte[] rawCursor = new byte[32];
        for (int i = 0; i < 32; i++) {
            rawJwt[i] = (byte) (0xE0 + (i % 32));
            rawCursor[i] = (byte) (0x20 + i);
        }
        String jwtSecret = Base64.getEncoder().encodeToString(rawJwt);
        String jwtSecretUrlAlias = Base64.getUrlEncoder().withoutPadding().encodeToString(rawJwt);
        String cursorSecret = Base64.getEncoder().encodeToString(rawCursor);

        // 1. Even with RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED=true at highest systemEnvironment precedence,
        //    @Profile("!prod") keeps AdminBootstrapRunner absent from a prod context.
        try (AnnotationConfigApplicationContext profileCheckCtx = new AnnotationConfigApplicationContext()) {
            profileCheckCtx.getEnvironment().setActiveProfiles("prod");
            profileCheckCtx.getEnvironment().getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                    StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                    Map.of("RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED", "true")
            ));
            profileCheckCtx.register(AdminBootstrapRunner.class);
            profileCheckCtx.refresh();
            assertThat(profileCheckCtx.getBeansOfType(AdminBootstrapRunner.class)).isEmpty();
        }

        // 2. Full prod context startup fails if RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED=true overrides application-prod.yml
        assertThatThrownBy(() -> {
            try (ConfigurableApplicationContext ignored = startProdContext(
                    testDbUrl,
                    testDbUser,
                    effectivePassword,
                    jwtSecret,
                    cursorSecret,
                    Map.of(
                            "RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED", "true",
                            "RETAILHIGH_BOOTSTRAP_ADMIN_EMAIL", "override@retailhigh.test",
                            "RETAILHIGH_BOOTSTRAP_ADMIN_NAME", "Override Admin",
                            "RETAILHIGH_BOOTSTRAP_ADMIN_PASSWORD", "OverridePass#2026!"
                    )
            )) {
                // Should fail before returning
            }
        })
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .satisfies(ex -> {
                    Throwable root = org.springframework.core.NestedExceptionUtils.getMostSpecificCause(ex);
                    assertThat(root.getMessage()).contains("RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED");
                    assertThat(root.getMessage()).doesNotContain("OverridePass#2026!");
                    assertThat(ex.toString()).doesNotContain("OverridePass#2026!");
                });

        // 3. Full prod context startup fails if JWT_HMAC_SECRET and CURSOR_HMAC_SECRET decode to same bytes
        assertThatThrownBy(() -> {
            try (ConfigurableApplicationContext ignored = startProdContext(
                    testDbUrl,
                    testDbUser,
                    effectivePassword,
                    jwtSecret,
                    jwtSecretUrlAlias,
                    Map.of()
            )) {
                // Should fail before returning
            }
        })
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .satisfies(ex -> {
                    Throwable root = org.springframework.core.NestedExceptionUtils.getMostSpecificCause(ex);
                    assertThat(root.getMessage()).contains("distinct");
                    assertThat(root.getMessage()).doesNotContain(jwtSecret);
                    assertThat(root.getMessage()).doesNotContain(jwtSecretUrlAlias);
                    assertThat(ex.toString()).doesNotContain(jwtSecret);
                    assertThat(ex.toString()).doesNotContain(jwtSecretUrlAlias);
                });

        // 4. Valid prod context starts cleanly without AdminBootstrapRunner or DevSampleDataRunner
        try (ConfigurableApplicationContext prodCtx = startProdContext(
                testDbUrl,
                testDbUser,
                effectivePassword,
                jwtSecret,
                cursorSecret,
                Map.of()
        )) {
            assertThat(prodCtx.getEnvironment().getActiveProfiles()).containsExactly("prod");
            assertThat(prodCtx.getBeansOfType(ProductionSafetyValidator.class)).hasSize(1);
            assertThat(prodCtx.getBeansOfType(AdminBootstrapRunner.class)).isEmpty();
            assertThat(prodCtx.getBeansOfType(DevSampleDataRunner.class)).isEmpty();
        }
    }

    private ConfigurableApplicationContext startProdContext(
            String dbUrl,
            String dbUser,
            String dbPassword,
            String jwtSecret,
            String cursorSecret,
            Map<String, Object> envOverrides
    ) {
        Map<String, Object> systemEnv = new java.util.HashMap<>(envOverrides);
        systemEnv.put("SPRING_PROFILES_ACTIVE", "prod");
        systemEnv.put("RETAILHIGH_DB_URL", dbUrl);
        systemEnv.put("RETAILHIGH_DB_USERNAME", dbUser);
        systemEnv.put("RETAILHIGH_DB_PASSWORD", dbPassword);
        systemEnv.put("JWT_HMAC_SECRET", jwtSecret);
        systemEnv.put("CURSOR_HMAC_SECRET", cursorSecret);

        StandardEnvironment prodEnv = new StandardEnvironment();
        prodEnv.getPropertySources().replace(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(
                        StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                        systemEnv
                )
        );

        return new SpringApplicationBuilder(RetailhighApplication.class)
                .environment(prodEnv)
                .web(WebApplicationType.NONE)
                .run("--spring.profiles.active=prod");
    }
}
