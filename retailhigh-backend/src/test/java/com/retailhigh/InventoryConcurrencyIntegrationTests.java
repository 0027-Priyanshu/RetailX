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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class InventoryConcurrencyIntegrationTests {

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
    void thirtyTwoConcurrentReservationsNeverOversellAndPreserveExactAvailableStock() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        StoreEntity store = saveStore("BLR-CONC1-" + suffix);
        UserEntity staff = saveUser("conc.staff." + suffix + "@retailhigh.in", UserRole.STAFF, store.getId(), "StaffPass#2026!");
        CategoryEntity category = saveCategory("Beverages " + suffix, "conc-beverages-" + suffix);
        BrandEntity brand = saveBrand("Tata Tea Conc " + suffix, "conc-tata-tea-" + suffix);
        ProductEntity product = saveProduct("SKU-CONC1-" + suffix, brand.getId(), category.getId());

        InventoryEntity inv = inventoryJpaRepository.saveAndFlush(
                new InventoryEntity(store.getId(), product.getId(), 10, 0, 2, LocalDate.of(2027, 6, 30), "A-12")
        );
        inventoryIds.add(inv.getId());

        String staffToken = login(staff.getEmail(), "StaffPass#2026!");

        int threads = 32;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            tasks.add(() -> {
                assertThat(startGate.await(10, TimeUnit.SECONDS)).isTrue();
                var result = restTestClient.patch()
                        .uri("/api/v1/inventory/" + inv.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"reserved_delta\":1}")
                        .exchange()
                        .expectBody()
                        .returnResult();
                int status = result.getStatus().value();
                if (status == 409) {
                    JsonNode err = jsonMapper.readTree(result.getResponseBody());
                    assertThat(err.get("error_code").asString()).isEqualTo("INSUFFICIENT_STOCK");
                }
                return status;
            });
        }

        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> task : tasks) {
            futures.add(pool.submit(task));
        }
        startGate.countDown();

        int successCount = 0;
        int conflictCount = 0;
        for (Future<Integer> future : futures) {
            int status = future.get(20, TimeUnit.SECONDS);
            if (status == 200) {
                successCount++;
            } else if (status == 409) {
                conflictCount++;
            } else {
                throw new AssertionError("Unexpected HTTP status: " + status);
            }
        }
        pool.shutdown();

        assertThat(successCount).isEqualTo(10);
        assertThat(conflictCount).isEqualTo(22);

        restTestClient.get()
                .uri("/api/v1/inventory/" + inv.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.quantity_on_hand").isEqualTo(10)
                .jsonPath("$.reserved_quantity").isEqualTo(10)
                .jsonPath("$.available_quantity").isEqualTo(0)
                .jsonPath("$.version").isEqualTo(10);
    }

    @Test
    void atomicPatchValidatesPatchFieldSemanticsVersionConflictsAndDbConstraints() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        StoreEntity store = saveStore("BLR-CONC2-" + suffix);
        UserEntity manager = saveUser("conc.mgr." + suffix + "@retailhigh.in", UserRole.STORE_MANAGER, store.getId(), "MgrPass#2026!");
        CategoryEntity category = saveCategory("Dairy " + suffix, "conc-dairy-" + suffix);
        BrandEntity brand = saveBrand("Amul Conc " + suffix, "conc-amul-" + suffix);
        ProductEntity product = saveProduct("SKU-CONC2-" + suffix, brand.getId(), category.getId());

        InventoryEntity inv = inventoryJpaRepository.saveAndFlush(
                new InventoryEntity(store.getId(), product.getId(), 20, 5, 4, LocalDate.of(2027, 1, 15), "C-03")
        );
        inventoryIds.add(inv.getId());

        String token = login(manager.getEmail(), "MgrPass#2026!");

        // Empty patch {} and expected_version-only patch -> 400 VALIDATION_ERROR
        restTestClient.patch()
                .uri("/api/v1/inventory/" + inv.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        restTestClient.patch()
                .uri("/api/v1/inventory/" + inv.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"expected_version\":0}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        // Explicit null on non-nullable quantity_delta -> 400 VALIDATION_ERROR
        restTestClient.patch()
                .uri("/api/v1/inventory/" + inv.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"quantity_delta\":null}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        // Clear nullable expiry_date & aisle_location + increment qty_delta with expected_version=0
        restTestClient.patch()
                .uri("/api/v1/inventory/" + inv.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"quantity_delta\":5,\"expiry_date\":null,\"aisle_location\":null,\"expected_version\":0}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.quantity_on_hand").isEqualTo(25)
                .jsonPath("$.available_quantity").isEqualTo(20)
                .jsonPath("$.expiry_date").isEmpty()
                .jsonPath("$.aisle_location").isEmpty()
                .jsonPath("$.version").isEqualTo(1);

        // Stale expected_version=0 -> 409 VERSION_CONFLICT
        restTestClient.patch()
                .uri("/api/v1/inventory/" + inv.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"quantity_delta\":1,\"expected_version\":0}")
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VERSION_CONFLICT");

        // Integer overflow delta -> 400 VALIDATION_ERROR rather than 500 (AUD-04)
        restTestClient.patch()
                .uri("/api/v1/inventory/" + inv.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"quantity_delta\":2147483647}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        // Direct DB constraint enforces reserved_quantity <= quantity_on_hand
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE inventory SET reserved_quantity = quantity_on_hand + 1 WHERE id = ?",
                inv.getId()
        )).hasMessageContaining("chk_inventory_reserved_lte_qty");
    }

    private StoreEntity saveStore(String code) {
        StoreEntity s = storeJpaRepository.saveAndFlush(new StoreEntity(
                code, "Store " + code, "+919876543210", null, "Road 1", null, null,
                "Area", "Bengaluru", "Bengaluru Urban", "Karnataka", "560001"
        ));
        storeIds.add(s.getId());
        return s;
    }

    private UserEntity saveUser(String email, UserRole role, UUID storeId, String pass) {
        UserEntity u = userJpaRepository.saveAndFlush(
                new UserEntity(email, email, passwordHashingService.hash(pass), role, storeId)
        );
        userIds.add(u.getId());
        return u;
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
