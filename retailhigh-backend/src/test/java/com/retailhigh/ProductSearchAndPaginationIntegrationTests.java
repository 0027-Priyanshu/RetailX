package com.retailhigh;

import com.retailhigh.entity.BrandEntity;
import com.retailhigh.entity.CategoryEntity;
import com.retailhigh.entity.ProductEntity;
import com.retailhigh.entity.StoreEntity;
import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.repository.jpa.BrandJpaRepository;
import com.retailhigh.repository.jpa.CategoryJpaRepository;
import com.retailhigh.repository.jpa.ProductJpaRepository;
import com.retailhigh.repository.jpa.StoreJpaRepository;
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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ProductSearchAndPaginationIntegrationTests {

    @Autowired
    private RestTestClient restTestClient;

    @Autowired
    private StoreJpaRepository storeJpaRepository;

    @Autowired
    private UserJpaRepository userJpaRepository;

    @Autowired
    private CategoryJpaRepository categoryJpaRepository;

    @Autowired
    private BrandJpaRepository brandJpaRepository;

    @Autowired
    private ProductJpaRepository productJpaRepository;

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
    private final List<UUID> storeIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (UUID id : productIds) {
            jdbcTemplate.update("DELETE FROM products WHERE id = ?", id);
        }
        for (UUID id : brandIds) {
            jdbcTemplate.update("DELETE FROM brands WHERE id = ?", id);
        }
        for (UUID id : categoryIds) {
            jdbcTemplate.update("DELETE FROM categories WHERE id = ?", id);
        }
        for (UUID id : userIds) {
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", id);
        }
        for (UUID id : storeIds) {
            jdbcTemplate.update("DELETE FROM stores WHERE id = ?", id);
        }
        productIds.clear();
        brandIds.clear();
        categoryIds.clear();
        userIds.clear();
        storeIds.clear();
    }

    @Test
    void multiModeSearchFacetsAndCursorPaginationWorkCorrectly() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long barcodeBase = 8900000000000L + (Math.abs(suffix.hashCode()) % 900_000_000L) * 10L;

        StoreEntity store1 = saveStore("BLR-SRCH1-" + suffix, true);
        StoreEntity store2 = saveStore("BLR-SRCH2-" + suffix, true);
        StoreEntity inactiveStore = saveStore("BLR-SRCH3-" + suffix, false);

        createUser("srch.cust." + suffix + "@retailhigh.in", UserRole.CUSTOMER, null, "Pass#2026!");
        createUser("srch.admin." + suffix + "@retailhigh.in", UserRole.ADMIN, null, "Pass#2026!");
        createUser("srch.staff.unassigned." + suffix + "@retailhigh.in", UserRole.STAFF, null, "Pass#2026!");
        createUser("srch.staff.inactive." + suffix + "@retailhigh.in", UserRole.STAFF, inactiveStore.getId(), "Pass#2026!");
        createUser("srch.staff.s1." + suffix + "@retailhigh.in", UserRole.STAFF, store1.getId(), "Pass#2026!");

        CategoryEntity attaCat = saveCategory("Atta & Flours " + suffix, "srch-atta-flours-" + suffix);
        CategoryEntity dalCat = saveCategory("Pulses & Dal " + suffix, "srch-pulses-dal-" + suffix);
        CategoryEntity oilCat = saveCategory("Cooking Oils " + suffix, "srch-cooking-oils-" + suffix);

        BrandEntity aashirvaad = saveBrand("Aashirvaad Test " + suffix, "srch-aashirvaad-" + suffix);
        BrandEntity tata = saveBrand("Tata Sampann Test " + suffix, "srch-tata-sampann-" + suffix);
        BrandEntity fortune = saveBrand("Fortune Test " + suffix, "srch-fortune-" + suffix);

        String skuAtta5Kg = "SKU-Atta-5KG-" + suffix;
        String barcodeDal1Kg = String.valueOf(barcodeBase + 3);
        ProductEntity p1 = saveProduct(skuAtta5Kg, String.valueOf(barcodeBase + 1), "Aashirvaad Whole Wheat Atta", "Chakki fresh atta", aashirvaad.getId(), attaCat.getId(), 32000, 28500, "5 kg");
        ProductEntity p2 = saveProduct("SKU-Atta-10KG-" + suffix, String.valueOf(barcodeBase + 2), "Aashirvaad Select Sharbati Atta", "Premium sharbati wheat flour", aashirvaad.getId(), attaCat.getId(), 62000, 56500, "10 kg");
        ProductEntity p3 = saveProduct("SKU-Dal-1KG-" + suffix, barcodeDal1Kg, "Tata Sampann Unpolished Toor Dal", "Rich protein arhar dal", tata.getId(), dalCat.getId(), 19500, 16900, "1 kg");
        ProductEntity p4 = saveProduct("SKU-Dal-500G-" + suffix, String.valueOf(barcodeBase + 4), "Tata Sampann Moong Dal", "Yellow split moong dal", tata.getId(), dalCat.getId(), 11000, 9500, "500 g");
        ProductEntity p5 = saveProduct("SKU-Oil-1L-" + suffix, String.valueOf(barcodeBase + 5), "Fortune Sunlite Refined Sunflower Oil", "Light cooking oil", fortune.getId(), oilCat.getId(), 17500, 14900, "1 L");

        String custToken = login("srch.cust." + suffix + "@retailhigh.in", "Pass#2026!");
        String adminToken = login("srch.admin." + suffix + "@retailhigh.in", "Pass#2026!");
        String unassignedToken = login("srch.staff.unassigned." + suffix + "@retailhigh.in", "Pass#2026!");
        String inactiveStaffToken = login("srch.staff.inactive." + suffix + "@retailhigh.in", "Pass#2026!");
        String staffStore1Token = login("srch.staff.s1." + suffix + "@retailhigh.in", "Pass#2026!");

        // Exact SKU hit (case-preserved)
        restTestClient.get()
                .uri("/api/v1/products?q=" + skuAtta5Kg)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items.length()").isEqualTo(1)
                .jsonPath("$.items[0].id").isEqualTo(p1.getId().toString());

        // Case mismatch in exact mode returns 0 hits
        restTestClient.get()
                .uri("/api/v1/products?q=" + skuAtta5Kg.toLowerCase() + "&mode=exact")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items.length()").isEqualTo(0);

        // Barcode lookup
        restTestClient.get()
                .uri("/api/v1/products?q=" + barcodeDal1Kg)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items.length()").isEqualTo(1)
                .jsonPath("$.items[0].id").isEqualTo(p3.getId().toString());

        // FTS search with brand + product words
        restTestClient.get()
                .uri("/api/v1/products?q=tata+toor+dal")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items.length()").isEqualTo(1)
                .jsonPath("$.items[0].id").isEqualTo(p3.getId().toString());

        // Fuzzy typo tolerance via auto-fallback from FTS 0 hits -> pg_trgm <%
        restTestClient.get()
                .uri("/api/v1/products?q=Ashirvad+Sharbti+Aata")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items[0].id").isEqualTo(p2.getId().toString());

        // Facet filters: brand + price range
        restTestClient.get()
                .uri("/api/v1/products?brand_id=" + tata.getId() + "&min_price_paise=10000&max_price_paise=18000")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items.length()").isEqualTo(1)
                .jsonPath("$.items[0].id").isEqualTo(p3.getId().toString());

        // Paginate across all 5 items with sort=price_asc, limit=2 (also tests cursor validation)
        List<UUID> collectedPriceAsc = collectAllPages(custToken, "/api/v1/products?sort=price_asc&limit=2");
        assertThat(collectedPriceAsc).containsExactly(p4.getId(), p5.getId(), p3.getId(), p1.getId(), p2.getId());

        // Paginate newest (created_at DESC, id DESC)
        List<UUID> collectedNewest = collectAllPages(custToken, "/api/v1/products?sort=newest&limit=2");
        assertThat(collectedNewest).containsExactly(p5.getId(), p4.getId(), p3.getId(), p2.getId(), p1.getId());

        // Paginate name_asc
        List<UUID> collectedNameAsc = collectAllPages(custToken, "/api/v1/products?sort=name_asc&limit=2");
        assertThat(collectedNameAsc).hasSize(5);

        // Paginate default sort=relevance WITHOUT q (regression test for AUD-01)
        List<UUID> collectedDefaultNoQ = collectAllPages(custToken, "/api/v1/products?limit=2");
        assertThat(collectedDefaultNoQ).containsExactlyInAnyOrder(p1.getId(), p2.getId(), p3.getId(), p4.getId(), p5.getId());

        // Paginate relevance with multi-hit FTS query
        List<UUID> collectedRelevance = collectAllPages(custToken, "/api/v1/products?q=atta&sort=relevance&limit=1");
        assertThat(collectedRelevance).containsExactlyInAnyOrder(p1.getId(), p2.getId());

        // Grab valid page 1 cursors to test mismatch & tamper errors
        byte[] page1 = restTestClient.get()
                .uri("/api/v1/products?q=dal&sort=newest&limit=1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .returnResult()
                .getResponseBody();
        String cursor = jsonMapper.readTree(page1).get("next_cursor").asString();
        assertThat(cursor).isNotBlank();

        // Filter/dir mismatch -> 400 CURSOR_QUERY_MISMATCH
        restTestClient.get()
                .uri("/api/v1/products?q=atta&sort=newest&limit=1&cursor=" + cursor)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("CURSOR_QUERY_MISMATCH");

        restTestClient.get()
                .uri("/api/v1/products?q=dal&sort=newest&dir=asc&limit=1&cursor=" + cursor)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("CURSOR_QUERY_MISMATCH");

        // Fixed-direction sorts reject incompatible dir -> 400 VALIDATION_ERROR (AUD-03)
        restTestClient.get()
                .uri("/api/v1/products?sort=price_asc&dir=desc")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        restTestClient.get()
                .uri("/api/v1/products?store_id=" + store1.getId() + "&sort=expiry_asc&dir=desc")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        // Tampered cursor -> 400 INVALID_CURSOR
        restTestClient.get()
                .uri("/api/v1/products?q=dal&sort=newest&limit=1&cursor=" + cursor + "X")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("INVALID_CURSOR");

        // STORE_ID_REQUIRED for ADMIN/CUSTOMER when in_stock_only=true or sort=expiry_asc without store_id
        restTestClient.get()
                .uri("/api/v1/products?in_stock_only=true")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_ID_REQUIRED");

        restTestClient.get()
                .uri("/api/v1/products?sort=expiry_asc")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_ID_REQUIRED");

        // Store access guard rules on /products
        restTestClient.get()
                .uri("/api/v1/products")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + unassignedToken)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_NOT_ASSIGNED");

        restTestClient.get()
                .uri("/api/v1/products")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inactiveStaffToken)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_INACTIVE");

        restTestClient.get()
                .uri("/api/v1/products?store_id=" + store2.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffStore1Token)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_ACCESS_DENIED");

        restTestClient.get()
                .uri("/api/v1/products?store_id=" + inactiveStore.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_NOT_FOUND");
    }

    private List<UUID> collectAllPages(String token, String baseUri) {
        Set<UUID> seen = new LinkedHashSet<>();
        List<UUID> ordered = new ArrayList<>();
        String cursor = null;
        do {
            String uri = cursor == null ? baseUri : baseUri + "&cursor=" + cursor;
            byte[] bytes = restTestClient.get()
                    .uri(uri)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .returnResult()
                    .getResponseBody();
            JsonNode root = jsonMapper.readTree(bytes);
            for (JsonNode item : root.get("items")) {
                UUID id = UUID.fromString(item.get("id").asString());
                assertThat(seen.add(id)).isTrue();
                ordered.add(id);
            }
            boolean hasNext = root.get("has_next").asBoolean();
            JsonNode nextNode = root.get("next_cursor");
            cursor = hasNext && nextNode != null && !nextNode.isNull() ? nextNode.asString() : null;
        } while (cursor != null);
        return ordered;
    }

    private StoreEntity saveStore(String code, boolean active) {
        StoreEntity store = new StoreEntity(
                code, "Store " + code, "+919876543210", null, "MG Road", null, null,
                "Central", "Bengaluru", "Bengaluru Urban", "Karnataka", "560001"
        );
        store.setActive(active);
        StoreEntity saved = storeJpaRepository.saveAndFlush(store);
        storeIds.add(saved.getId());
        return saved;
    }

    private void createUser(String email, UserRole role, UUID storeId, String password) {
        UserEntity user = new UserEntity(email, email, passwordHashingService.hash(password), role, storeId);
        userIds.add(userJpaRepository.saveAndFlush(user).getId());
    }

    private CategoryEntity saveCategory(String name, String slug) {
        CategoryEntity saved = categoryJpaRepository.saveAndFlush(new CategoryEntity(name, slug, null, null, true));
        categoryIds.add(saved.getId());
        return saved;
    }

    private BrandEntity saveBrand(String name, String slug) {
        BrandEntity saved = brandJpaRepository.saveAndFlush(new BrandEntity(name, slug, true));
        brandIds.add(saved.getId());
        return saved;
    }

    private ProductEntity saveProduct(
            String sku,
            String barcode,
            String name,
            String desc,
            UUID brandId,
            UUID categoryId,
            int mrp,
            int selling,
            String unit
    ) {
        ProductEntity saved = productJpaRepository.saveAndFlush(new ProductEntity(
                sku, barcode, name, desc, brandId, categoryId, mrp, selling, (short) 500, unit, BigDecimal.ONE, true
        ));
        productIds.add(saved.getId());
        return saved;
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
        return jsonMapper.readTree(bytes).get("access_token").asString();
    }
}
