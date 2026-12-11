package com.retailhigh;

import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.repository.jpa.UserJpaRepository;
import com.retailhigh.security.PasswordHashingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CatalogueAndProductControllerIntegrationTests {

    @Autowired
    private RestTestClient restTestClient;

    @Autowired
    private UserJpaRepository userJpaRepository;

    @Autowired
    private PasswordHashingService passwordHashingService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    private final List<UUID> productIds = new ArrayList<>();
    private final List<UUID> brandIds = new ArrayList<>();
    private final List<UUID> categoryIds = new ArrayList<>();
    private final List<UUID> userIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (UUID id : productIds) {
            jdbcTemplate.update("DELETE FROM products WHERE id = ?", id);
        }
        for (UUID id : brandIds) {
            jdbcTemplate.update("DELETE FROM brands WHERE id = ?", id);
        }
        for (int i = categoryIds.size() - 1; i >= 0; i--) {
            jdbcTemplate.update("DELETE FROM categories WHERE id = ?", categoryIds.get(i));
        }
        for (UUID id : userIds) {
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", id);
        }
        productIds.clear();
        brandIds.clear();
        categoryIds.clear();
        userIds.clear();
    }

    @Test
    void categoryBrandAndProductCrudEnforcesRbacValidationAndConstraints() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String brandName = "Aashirvaad Test " + suffix;
        String brandSlug = "aashirvaad-test-" + suffix;
        String parentSlug = "staples-test-" + suffix;
        String childSlug = "atta-flours-test-" + suffix;
        String productSku = "SKU-ASH-5KG-" + suffix;
        String otherSku = "SKU-OTHER-" + suffix;
        String badPriceSku = "SKU-BAD-PRICE-" + suffix;
        String badRefSku = "SKU-BAD-REF-" + suffix;
        String barcode = "890" + String.format("%010d", Math.abs(suffix.hashCode()) % 10_000_000_000L);

        createUser("cat.admin." + suffix + "@retailhigh.in", UserRole.ADMIN, "AdminPass#2026!");
        createUser("cat.cust." + suffix + "@retailhigh.in", UserRole.CUSTOMER, "CustPass#2026!");

        String adminToken = login("cat.admin." + suffix + "@retailhigh.in", "AdminPass#2026!");
        String custToken = login("cat.cust." + suffix + "@retailhigh.in", "CustPass#2026!");

        // Customer cannot create category/brand/product -> 403
        restTestClient.post()
                .uri("/api/v1/categories")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"Staples\",\"slug\":\"" + parentSlug + "\"}")
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("FORBIDDEN");

        // Admin creates parent & child category
        byte[] parentCatBytes = restTestClient.post()
                .uri("/api/v1/categories")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"Staples\",\"slug\":\"" + parentSlug + "\",\"description\":\"Daily grains\"}")
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().exists(HttpHeaders.LOCATION)
                .expectBody()
                .jsonPath("$.slug").isEqualTo(parentSlug)
                .returnResult()
                .getResponseBody();
        UUID parentCatId = UUID.fromString(jsonMapper.readTree(parentCatBytes).get("id").asString());
        categoryIds.add(parentCatId);

        byte[] childCatBytes = restTestClient.post()
                .uri("/api/v1/categories")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"name":"Atta & Flours","slug":"%s","parent_id":"%s"}
                        """.formatted(childSlug, parentCatId))
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.parent_id").isEqualTo(parentCatId.toString())
                .returnResult()
                .getResponseBody();
        UUID childCatId = UUID.fromString(jsonMapper.readTree(childCatBytes).get("id").asString());
        categoryIds.add(childCatId);

        // Duplicate slug -> 409 DUPLICATE_SLUG
        restTestClient.post()
                .uri("/api/v1/categories")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"Other\",\"slug\":\"" + parentSlug + "\"}")
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("DUPLICATE_SLUG");

        // Patch category description to null using PatchField
        restTestClient.patch()
                .uri("/api/v1/categories/" + parentCatId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"description\":null}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.description").isEmpty();

        // Multi-hop category hierarchy cycle -> 400 VALIDATION_ERROR (AUD-09)
        restTestClient.patch()
                .uri("/api/v1/categories/" + parentCatId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"parent_id\":\"" + childCatId + "\"}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        // Admin creates brand, customer can list brands
        byte[] brandBytes = restTestClient.post()
                .uri("/api/v1/brands")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"" + brandName + "\",\"slug\":\"" + brandSlug + "\"}")
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().exists(HttpHeaders.LOCATION)
                .expectBody()
                .returnResult()
                .getResponseBody();
        UUID brandId = UUID.fromString(jsonMapper.readTree(brandBytes).get("id").asString());
        brandIds.add(brandId);

        restTestClient.get()
                .uri("/api/v1/brands?q=" + suffix)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items[0].id").isEqualTo(brandId.toString());

        // Duplicate brand name -> 409 DUPLICATE_NAME
        restTestClient.post()
                .uri("/api/v1/brands")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"" + brandName + "\",\"slug\":\"other-slug-" + suffix + "\"}")
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("DUPLICATE_NAME");

        // Invalid pricing: selling_price_paise > mrp_paise -> 400
        restTestClient.post()
                .uri("/api/v1/products")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "sku":"%s",
                          "name":"Bad Price Atta",
                          "brand_id":"%s",
                          "category_id":"%s",
                          "mrp_paise":25000,
                          "selling_price_paise":26000,
                          "gst_bps":500,
                          "unit_label":"5 kg"
                        }
                        """.formatted(badPriceSku, brandId, childCatId))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        // Unknown brand -> 422 INVALID_REFERENCE
        restTestClient.post()
                .uri("/api/v1/products")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "sku":"%s",
                          "name":"Bad Ref Atta",
                          "brand_id":"%s",
                          "category_id":"%s",
                          "mrp_paise":25000,
                          "selling_price_paise":23000,
                          "gst_bps":500,
                          "unit_label":"5 kg"
                        }
                        """.formatted(badRefSku, UUID.randomUUID(), childCatId))
                .exchange()
                .expectStatus().isEqualTo(422)
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("INVALID_REFERENCE");

        // Valid product creation -> 201 + search_vector populated by trigger
        byte[] prodBytes = restTestClient.post()
                .uri("/api/v1/products")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "sku":"%s",
                          "barcode":"%s",
                          "name":"Aashirvaad Whole Wheat Atta",
                          "description":"Chakki fresh whole wheat flour",
                          "brand_id":"%s",
                          "category_id":"%s",
                          "mrp_paise":32000,
                          "selling_price_paise":28500,
                          "gst_bps":0,
                          "unit_label":"5 kg",
                          "pack_size":5.000
                        }
                        """.formatted(productSku, barcode, brandId, childCatId))
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().exists(HttpHeaders.LOCATION)
                .expectBody()
                .jsonPath("$.sku").isEqualTo(productSku)
                .jsonPath("$.brand_name").isEqualTo(brandName)
                .jsonPath("$.category_name").isEqualTo("Atta & Flours")
                .returnResult()
                .getResponseBody();

        UUID productId = UUID.fromString(jsonMapper.readTree(prodBytes).get("id").asString());
        productIds.add(productId);

        String sv = jdbcTemplate.queryForObject(
                "SELECT search_vector::text FROM products WHERE id = ?",
                String.class,
                productId
        );
        assertThat(sv).contains("aashirvaad", "wheat", "atta");

        // Duplicate barcode -> 409 DUPLICATE_BARCODE
        restTestClient.post()
                .uri("/api/v1/products")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "sku":"%s",
                          "barcode":"%s",
                          "name":"Duplicate Barcode",
                          "brand_id":"%s",
                          "category_id":"%s",
                          "mrp_paise":10000,
                          "selling_price_paise":9500,
                          "gst_bps":0,
                          "unit_label":"1 kg"
                        }
                        """.formatted(otherSku, barcode, brandId, childCatId))
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("DUPLICATE_BARCODE");

        // DB constraint rejects selling_price_paise > mrp_paise even directly
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE products SET selling_price_paise = mrp_paise + 100 WHERE id = ?",
                productId
        )).hasMessageContaining("chk_products_selling_lte_mrp");

        // Customer GET /api/v1/products/{id} -> 200 OK
        restTestClient.get()
                .uri("/api/v1/products/" + productId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(productId.toString());

        // Patch barcode to null and update selling_price_paise
        restTestClient.patch()
                .uri("/api/v1/products/" + productId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"barcode\":null,\"selling_price_paise\":27900}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.barcode").isEmpty()
                .jsonPath("$.selling_price_paise").isEqualTo(27900);
    }

    private void createUser(String email, UserRole role, String password) {
        UserEntity user = new UserEntity(email, email, passwordHashingService.hash(password), role, null);
        userIds.add(userJpaRepository.saveAndFlush(user).getId());
    }

    private String login(String email, String password) {
        byte[] bytes = restTestClient.post()
                .uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .returnResult()
                .getResponseBody();
        JsonNode node = jsonMapper.readTree(bytes);
        return node.get("access_token").asString();
    }
}
