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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class InventoryCreationIntegrationTests {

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
    void createInventoryEnforcesValidationStoreScopingDuplicate409AndExistence() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        StoreEntity store1 = saveStore("BLR-IC1-" + suffix, true);
        StoreEntity store2 = saveStore("BLR-IC2-" + suffix, true);
        StoreEntity inactiveStore = saveStore("BLR-IC3-" + suffix, false);

        saveUser("ic.admin." + suffix + "@retailhigh.in", UserRole.ADMIN, null, "AdminPass#2026!");
        saveUser("ic.mgr1." + suffix + "@retailhigh.in", UserRole.STORE_MANAGER, store1.getId(), "MgrPass#2026!");
        saveUser("ic.staff1." + suffix + "@retailhigh.in", UserRole.STAFF, store1.getId(), "StaffPass#2026!");
        saveUser("ic.unassigned." + suffix + "@retailhigh.in", UserRole.STAFF, null, "StaffPass#2026!");
        saveUser("ic.cust." + suffix + "@retailhigh.in", UserRole.CUSTOMER, null, "CustPass#2026!");

        CategoryEntity cat = saveCategory("Staples " + suffix, "ic-staples-" + suffix);
        BrandEntity brand = saveBrand("Fortune IC " + suffix, "ic-fortune-" + suffix);
        ProductEntity p1 = saveProduct("SKU-IC1-" + suffix, brand.getId(), cat.getId());
        ProductEntity p2 = saveProduct("SKU-IC2-" + suffix, brand.getId(), cat.getId());

        String adminToken = login("ic.admin." + suffix + "@retailhigh.in", "AdminPass#2026!");
        String mgr1Token = login("ic.mgr1." + suffix + "@retailhigh.in", "MgrPass#2026!");
        String staff1Token = login("ic.staff1." + suffix + "@retailhigh.in", "StaffPass#2026!");
        String unassignedToken = login("ic.unassigned." + suffix + "@retailhigh.in", "StaffPass#2026!");
        String custToken = login("ic.cust." + suffix + "@retailhigh.in", "CustPass#2026!");

        // 1. Successful creation by STAFF without store_id (auto-scoped to store1)
        byte[] staffCreatedBody = restTestClient.post()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + staff1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "product_id": "%s",
                          "quantity_on_hand": 40,
                          "reserved_quantity": 5,
                          "reorder_threshold": 8,
                          "expiry_date": "2027-05-01",
                          "aisle_location": "Aisle-02"
                        }
                        """.formatted(p1.getId()))
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().exists(HttpHeaders.LOCATION)
                .expectBody()
                .jsonPath("$.store_id").isEqualTo(store1.getId().toString())
                .jsonPath("$.quantity_on_hand").isEqualTo(40)
                .jsonPath("$.reserved_quantity").isEqualTo(5)
                .jsonPath("$.available_quantity").isEqualTo(35)
                .jsonPath("$.version").isEqualTo(0)
                .returnResult()
                .getResponseBody();
        UUID createdInvId = UUID.fromString(jsonMapper.readTree(staffCreatedBody).get("id").asString());
        inventoryIds.add(createdInvId);

        // 2. Duplicate creation -> 409 INVENTORY_ALREADY_EXISTS & existing stock is NOT overwritten
        restTestClient.post()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + mgr1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "store_id": "%s",
                          "product_id": "%s",
                          "quantity_on_hand": 999
                        }
                        """.formatted(store1.getId(), p1.getId()))
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("INVENTORY_ALREADY_EXISTS");

        restTestClient.get()
                .uri("/api/v1/inventory/" + createdInvId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + staff1Token)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.quantity_on_hand").isEqualTo(40);

        // 3. Invalid quantities: negative and reserved > on_hand -> 400 VALIDATION_ERROR
        restTestClient.post()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + staff1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"product_id\":\"" + p2.getId() + "\",\"quantity_on_hand\":-1}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        restTestClient.post()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + staff1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"product_id\":\"" + p2.getId() + "\",\"quantity_on_hand\":5,\"reserved_quantity\":6}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        // 4. Nonexistent product / nonexistent store / inactive store / ADMIN missing store_id
        restTestClient.post()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"store_id\":\"" + store2.getId() + "\",\"product_id\":\"" + UUID.randomUUID() + "\",\"quantity_on_hand\":10}")
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("PRODUCT_NOT_FOUND");

        restTestClient.post()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"store_id\":\"" + UUID.randomUUID() + "\",\"product_id\":\"" + p2.getId() + "\",\"quantity_on_hand\":10}")
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_NOT_FOUND");

        restTestClient.post()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"store_id\":\"" + inactiveStore.getId() + "\",\"product_id\":\"" + p2.getId() + "\",\"quantity_on_hand\":10}")
                .exchange()
                .expectStatus().isEqualTo(422)
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_INACTIVE");

        restTestClient.post()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"product_id\":\"" + p2.getId() + "\",\"quantity_on_hand\":10}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_ID_REQUIRED");

        // 5. Unauthorized user (CUSTOMER -> 403, unassigned STAFF -> 403 STORE_NOT_ASSIGNED)
        restTestClient.post()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"store_id\":\"" + store1.getId() + "\",\"product_id\":\"" + p2.getId() + "\",\"quantity_on_hand\":10}")
                .exchange()
                .expectStatus().isForbidden();

        restTestClient.post()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + unassignedToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"product_id\":\"" + p2.getId() + "\",\"quantity_on_hand\":10}")
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_NOT_ASSIGNED");

        // 6. Cross-store access (mgr1 targeting store2 -> 403 STORE_ACCESS_DENIED)
        restTestClient.post()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + mgr1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"store_id\":\"" + store2.getId() + "\",\"product_id\":\"" + p2.getId() + "\",\"quantity_on_hand\":10}")
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_ACCESS_DENIED");
    }

    @Test
    void concurrentCreateInventoryAllowsExactlyOneCreatorAndRejectsDuplicatesWith409() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        StoreEntity store = saveStore("BLR-ICC-" + suffix, true);
        saveUser("ic.conc.admin." + suffix + "@retailhigh.in", UserRole.ADMIN, null, "AdminPass#2026!");
        CategoryEntity cat = saveCategory("Oils " + suffix, "ic-oils-" + suffix);
        BrandEntity brand = saveBrand("Saffola IC " + suffix, "ic-saffola-" + suffix);
        ProductEntity product = saveProduct("SKU-IC-CONC-" + suffix, brand.getId(), cat.getId());

        String adminToken = login("ic.conc.admin." + suffix + "@retailhigh.in", "AdminPass#2026!");

        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch gate = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int qty = 100 + i;
            tasks.add(() -> {
                assertThat(gate.await(10, TimeUnit.SECONDS)).isTrue();
                var res = restTestClient.post()
                        .uri("/api/v1/inventory")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("""
                                {
                                  "store_id": "%s",
                                  "product_id": "%s",
                                  "quantity_on_hand": %d
                                }
                                """.formatted(store.getId(), product.getId(), qty))
                        .exchange()
                        .expectBody()
                        .returnResult();
                int status = res.getStatus().value();
                if (status == 201) {
                    UUID id = UUID.fromString(jsonMapper.readTree(res.getResponseBody()).get("id").asString());
                    synchronized (inventoryIds) {
                        inventoryIds.add(id);
                    }
                } else if (status == 409) {
                    JsonNode err = jsonMapper.readTree(res.getResponseBody());
                    assertThat(err.get("error_code").asString()).isEqualTo("INVENTORY_ALREADY_EXISTS");
                }
                return status;
            });
        }

        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> t : tasks) {
            futures.add(pool.submit(t));
        }
        gate.countDown();

        int createdCount = 0;
        int conflictCount = 0;
        for (Future<Integer> f : futures) {
            int s = f.get(20, TimeUnit.SECONDS);
            if (s == 201) {
                createdCount++;
            } else if (s == 409) {
                conflictCount++;
            } else {
                throw new AssertionError("Unexpected status: " + s);
            }
        }
        pool.shutdown();

        assertThat(createdCount).isEqualTo(1);
        assertThat(conflictCount).isEqualTo(threads - 1);

        Integer rowCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM inventory WHERE store_id = ? AND product_id = ?",
                Integer.class,
                store.getId(),
                product.getId()
        );
        assertThat(rowCount).isEqualTo(1);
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
