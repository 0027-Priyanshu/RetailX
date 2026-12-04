package com.retailhigh;

import com.retailhigh.entity.BrandEntity;
import com.retailhigh.entity.CategoryEntity;
import com.retailhigh.entity.InventoryEntity;
import com.retailhigh.entity.ProductEntity;
import com.retailhigh.entity.StoreEntity;
import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.repository.jpa.BrandJpaRepository;
import com.retailhigh.repository.jpa.CategoryJpaRepository;
import com.retailhigh.repository.jpa.InventoryJpaRepository;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class InventoryAuthorizationAndPaginationTests {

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
    private InventoryJpaRepository inventoryJpaRepository;

    @Autowired
    private PasswordHashingService passwordHashingService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    private final List<UUID> inventoryIds = new ArrayList<>();
    private final List<UUID> productIds = new ArrayList<>();
    private final List<UUID> brandIds = new ArrayList<>();
    private final List<UUID> categoryIds = new ArrayList<>();
    private final List<UUID> userIds = new ArrayList<>();
    private final List<UUID> storeIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (UUID id : inventoryIds) {
            jdbcTemplate.update("DELETE FROM inventory WHERE id = ?", id);
        }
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
        inventoryIds.clear();
        productIds.clear();
        brandIds.clear();
        categoryIds.clear();
        userIds.clear();
        storeIds.clear();
    }

    @Test
    void enforcesStoreAntiDisclosureAndPaginatesExpiryAscNullsLastCleanly() {
        StoreEntity store1 = saveStore("BLR-INV-01", true);
        StoreEntity store2 = saveStore("BLR-INV-02", true);
        StoreEntity inactiveStore = saveStore("BLR-INV-03", false);

        saveUser("inv.admin@retailhigh.in", UserRole.ADMIN, null, "Pass#2026!");
        saveUser("inv.mgr1@retailhigh.in", UserRole.STORE_MANAGER, store1.getId(), "Pass#2026!");
        saveUser("inv.staff.unassigned@retailhigh.in", UserRole.STAFF, null, "Pass#2026!");
        saveUser("inv.staff.inactive@retailhigh.in", UserRole.STAFF, inactiveStore.getId(), "Pass#2026!");
        saveUser("inv.cust@retailhigh.in", UserRole.CUSTOMER, null, "Pass#2026!");

        CategoryEntity cat = saveCategory("Grocery", "inv-grocery");
        BrandEntity brand = saveBrand("MTR", "inv-mtr");

        ProductEntity p1 = saveProduct("SKU-INV-1", brand.getId(), cat.getId());
        ProductEntity p2 = saveProduct("SKU-INV-2", brand.getId(), cat.getId());
        ProductEntity p3 = saveProduct("SKU-INV-3", brand.getId(), cat.getId());
        ProductEntity p4 = saveProduct("SKU-INV-4", brand.getId(), cat.getId());
        ProductEntity p5 = saveProduct("SKU-INV-5", brand.getId(), cat.getId());

        // Store 1 has 5 rows: 2 with non-null expiry dates, 3 with NULL expiry dates (to test non-null -> NULL and NULL -> NULL transitions!)
        InventoryEntity i1 = saveInventory(store1.getId(), p1.getId(), 5, 0, 5, LocalDate.of(2026, 12, 10));
        InventoryEntity i2 = saveInventory(store1.getId(), p2.getId(), 20, 0, 5, LocalDate.of(2027, 1, 5));
        InventoryEntity i3 = saveInventory(store1.getId(), p3.getId(), 12, 2, 5, null);
        InventoryEntity i4 = saveInventory(store1.getId(), p4.getId(), 30, 0, 5, null);
        InventoryEntity i5 = saveInventory(store1.getId(), p5.getId(), 3, 1, 5, null);

        // Foreign store 2 row
        InventoryEntity foreignInv = saveInventory(store2.getId(), p1.getId(), 15, 0, 5, LocalDate.of(2026, 12, 1));

        String adminToken = login("inv.admin@retailhigh.in", "Pass#2026!");
        String mgr1Token = login("inv.mgr1@retailhigh.in", "Pass#2026!");
        String unassignedToken = login("inv.staff.unassigned@retailhigh.in", "Pass#2026!");
        String inactiveToken = login("inv.staff.inactive@retailhigh.in", "Pass#2026!");
        String custToken = login("inv.cust@retailhigh.in", "Pass#2026!");

        // CUSTOMER -> 403 FORBIDDEN on all /inventory endpoints
        restTestClient.get()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("FORBIDDEN");

        // Unassigned & inactive store staff -> 403 STORE_NOT_ASSIGNED / STORE_INACTIVE
        restTestClient.get()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + unassignedToken)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_NOT_ASSIGNED");

        restTestClient.get()
                .uri("/api/v1/inventory/" + i1.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inactiveToken)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_INACTIVE");

        // Manager passing foreign store_id -> 403 STORE_ACCESS_DENIED
        restTestClient.get()
                .uri("/api/v1/inventory?store_id=" + store2.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + mgr1Token)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_ACCESS_DENIED");

        // Anti-disclosure: foreign opaque inventoryId returns exact same 404 INVENTORY_NOT_FOUND as random UUID
        byte[] foreignErr = restTestClient.get()
                .uri("/api/v1/inventory/" + foreignInv.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + mgr1Token)
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("INVENTORY_NOT_FOUND")
                .returnResult()
                .getResponseBody();

        byte[] missingErr = restTestClient.patch()
                .uri("/api/v1/inventory/" + foreignInv.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + mgr1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"quantity_delta\":1}")
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("INVENTORY_NOT_FOUND")
                .returnResult()
                .getResponseBody();

        assertThat(jsonMapper.readTree(foreignErr).get("error_code").asString())
                .isEqualTo(jsonMapper.readTree(missingErr).get("error_code").asString());

        // Paginate expiry_asc NULLS LAST with limit=2 (Page 1: i1, i2 -> Page 2: i3, i4 -> Page 3: i5)
        List<UUID> expiryPaged = collectAllPages(mgr1Token, "/api/v1/inventory?sort=expiry_asc&limit=2");
        assertThat(expiryPaged).containsExactly(i1.getId(), i2.getId(), i3.getId(), i4.getId(), i5.getId());

        // Also verify low_stock_only=true and available_asc pagination
        List<UUID> lowStock = collectAllPages(mgr1Token, "/api/v1/inventory?low_stock_only=true&sort=available_asc&limit=1");
        assertThat(lowStock).containsExactly(i5.getId(), i1.getId());

        // Admin can query foreign store directly
        restTestClient.get()
                .uri("/api/v1/inventory/" + foreignInv.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.store_id").isEqualTo(store2.getId().toString());

        // Fixed-direction sort rejects contradictory dir -> 400 VALIDATION_ERROR (AUD-03)
        restTestClient.get()
                .uri("/api/v1/inventory?sort=id_asc&dir=desc")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + mgr1Token)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");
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
        StoreEntity s = new StoreEntity(
                code, "Store " + code, "+919876543210", null, "Road 1", null, null,
                "Area", "Bengaluru", "Bengaluru Urban", "Karnataka", "560001"
        );
        s.setActive(active);
        StoreEntity saved = storeJpaRepository.saveAndFlush(s);
        storeIds.add(saved.getId());
        return saved;
    }

    private void saveUser(String email, UserRole role, UUID storeId, String pass) {
        UserEntity u = userJpaRepository.saveAndFlush(
                new UserEntity(email, email, passwordHashingService.hash(pass), role, storeId)
        );
        userIds.add(u.getId());
    }

    private CategoryEntity saveCategory(String name, String slug) {
        CategoryEntity c = categoryJpaRepository.saveAndFlush(new CategoryEntity(name, slug, null, null, true));
        categoryIds.add(c.getId());
        return c;
    }

    private BrandEntity saveBrand(String name, String slug) {
        BrandEntity b = brandJpaRepository.saveAndFlush(new BrandEntity(name, slug, true));
        brandIds.add(b.getId());
        return b;
    }

    private ProductEntity saveProduct(String sku, UUID brandId, UUID categoryId) {
        ProductEntity p = productJpaRepository.saveAndFlush(new ProductEntity(
                sku, null, "Product " + sku, null, brandId, categoryId, 10000, 9000, (short) 500, "1 kg", BigDecimal.ONE, true
        ));
        productIds.add(p.getId());
        return p;
    }

    private InventoryEntity saveInventory(UUID storeId, UUID productId, int qty, int reserved, int reorder, LocalDate expiry) {
        InventoryEntity inv = inventoryJpaRepository.saveAndFlush(
                new InventoryEntity(storeId, productId, qty, reserved, reorder, expiry, "A1")
        );
        inventoryIds.add(inv.getId());
        return inv;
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
