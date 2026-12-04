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
class ProductStoreAvailabilityIntegrationTests {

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
    void scopesAvailabilityByRoleSupportsInStockOnlyAndPaginatesExpiryAscNullsLast() {
        StoreEntity store1 = saveStore("BLR-AVAIL-01");
        StoreEntity store2 = saveStore("BLR-AVAIL-02");

        saveUser("avail.staff1@retailhigh.in", UserRole.STAFF, store1.getId(), "Pass#2026!");
        saveUser("avail.cust@retailhigh.in", UserRole.CUSTOMER, null, "Pass#2026!");

        CategoryEntity cat = saveCategory("Snacks", "avail-snacks");
        BrandEntity brand = saveBrand("Haldiram", "avail-haldiram");

        ProductEntity p1 = saveProduct("SKU-AV-1", "Haldiram Aloo Bhujia", brand.getId(), cat.getId());
        ProductEntity p2 = saveProduct("SKU-AV-2", "Haldiram Moong Dal", brand.getId(), cat.getId());
        ProductEntity p3 = saveProduct("SKU-AV-3", "Haldiram Khatta Meetha", brand.getId(), cat.getId());
        ProductEntity p4 = saveProduct("SKU-AV-4", "Haldiram Soan Papdi", brand.getId(), cat.getId());

        // Store 1: p1 stocked with early expiry, p2 stocked with later expiry, p3 stocked with NULL expiry (zero available!), p4 unstocked in store 1
        saveInventory(store1.getId(), p1.getId(), 15, 3, LocalDate.of(2026, 12, 15));
        saveInventory(store1.getId(), p2.getId(), 8, 0, LocalDate.of(2027, 2, 1));
        saveInventory(store1.getId(), p3.getId(), 5, 5, null);

        // Store 2 has p4 stocked
        saveInventory(store2.getId(), p4.getId(), 10, 0, LocalDate.of(2026, 12, 5));

        String staff1Token = login("avail.staff1@retailhigh.in", "Pass#2026!");
        String custToken = login("avail.cust@retailhigh.in", "Pass#2026!");

        // Staff omitting store_id on GET /api/v1/products/{id} gets store1 availability (including expiry_date)
        restTestClient.get()
                .uri("/api/v1/products/" + p1.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + staff1Token)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.store_availability.store_id").isEqualTo(store1.getId().toString())
                .jsonPath("$.store_availability.in_stock").isEqualTo(true)
                .jsonPath("$.store_availability.available_quantity").isEqualTo(12)
                .jsonPath("$.store_availability.expiry_date").isEqualTo("2026-12-15");

        // Customer passing store1 gets public-safe availability only (no expiry_date, no quantity_on_hand)
        restTestClient.get()
                .uri("/api/v1/products/" + p1.getId() + "?store_id=" + store1.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.store_availability.store_id").isEqualTo(store1.getId().toString())
                .jsonPath("$.store_availability.in_stock").isEqualTo(true)
                .jsonPath("$.store_availability.available_quantity").isEqualTo(12)
                .jsonPath("$.store_availability.expiry_date").doesNotExist();

        // Customer querying p4 at store1 (unstocked) -> store_availability is null
        restTestClient.get()
                .uri("/api/v1/products/" + p4.getId() + "?store_id=" + store1.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.store_availability").isEmpty();

        // Staff auto-scoped in_stock_only=true returns only p1 & p2 (excludes p3 available=0 and p4 unstocked)
        List<UUID> inStockStaff = collectAllPages(
                staff1Token,
                "/api/v1/products?brand_id=" + brand.getId() + "&in_stock_only=true&sort=expiry_asc&limit=1"
        );
        assertThat(inStockStaff).containsExactly(p1.getId(), p2.getId());

        // Staff expiry_asc with in_stock_only=false transitions non-null dates -> NULL expiry dates across pages
        List<UUID> allExpiryStaff = collectAllPages(
                staff1Token,
                "/api/v1/products?brand_id=" + brand.getId() + "&in_stock_only=false&sort=expiry_asc&limit=2"
        );
        assertThat(allExpiryStaff).containsExactly(p1.getId(), p2.getId(), p3.getId(), p4.getId());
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

    private StoreEntity saveStore(String code) {
        StoreEntity s = storeJpaRepository.saveAndFlush(new StoreEntity(
                code, "Store " + code, "+919876543210", null, "Road 1", null, null,
                "Area", "Bengaluru", "Bengaluru Urban", "Karnataka", "560001"
        ));
        storeIds.add(s.getId());
        return s;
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

    private ProductEntity saveProduct(String sku, String name, UUID brandId, UUID categoryId) {
        ProductEntity p = productJpaRepository.saveAndFlush(new ProductEntity(
                sku, null, name, null, brandId, categoryId, 10000, 9000, (short) 500, "200 g", BigDecimal.ONE, true
        ));
        productIds.add(p.getId());
        return p;
    }

    private void saveInventory(UUID storeId, UUID productId, int qty, int reserved, LocalDate expiry) {
        InventoryEntity inv = inventoryJpaRepository.saveAndFlush(
                new InventoryEntity(storeId, productId, qty, reserved, 2, expiry, "B1")
        );
        inventoryIds.add(inv.getId());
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
