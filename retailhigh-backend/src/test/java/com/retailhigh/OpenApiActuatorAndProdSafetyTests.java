package com.retailhigh;

import com.retailhigh.config.ProductionSafetyValidator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OpenApiActuatorAndProdSafetyTests {

    @Autowired
    private RestTestClient restTestClient;

    @Autowired
    private JsonMapper jsonMapper;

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
    void productionSafetyValidatorRejectsMissingCredentials() {
        assertThatThrownBy(() -> new ProductionSafetyValidator("", "user", "secret"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RETAILHIGH_DB_URL");
        assertThatThrownBy(() -> new ProductionSafetyValidator("jdbc:postgresql://db:5432/retailhigh", " ", "secret"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RETAILHIGH_DB_USERNAME");
        assertThatThrownBy(() -> new ProductionSafetyValidator("jdbc:postgresql://db:5432/retailhigh", "user", ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RETAILHIGH_DB_PASSWORD");

        ProductionSafetyValidator valid = new ProductionSafetyValidator(
                "jdbc:postgresql://db:5432/retailhigh", "retailhigh_app", "strong-password"
        );
        assertThat(valid).isNotNull();
    }
}
