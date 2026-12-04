package com.retailhigh;

import com.retailhigh.common.UuidV7Generator;
import com.retailhigh.entity.BrandEntity;
import com.retailhigh.entity.CategoryEntity;
import com.retailhigh.entity.ProductEntity;
import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.exception.LeaseLostException;
import com.retailhigh.repository.jdbc.SearchSyncJobJdbcRepository;
import com.retailhigh.repository.jdbc.SearchSyncJobJdbcRepository.SearchSyncJobRow;
import com.retailhigh.repository.jpa.BrandJpaRepository;
import com.retailhigh.repository.jpa.CategoryJpaRepository;
import com.retailhigh.repository.jpa.ProductJpaRepository;
import com.retailhigh.repository.jpa.UserJpaRepository;
import com.retailhigh.security.PasswordHashingService;
import com.retailhigh.service.search.SearchSyncWorker;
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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class SearchSyncWorkerAndLeaseFencingTests {

    @Autowired
    private RestTestClient restTestClient;

    @Autowired
    private BrandJpaRepository brandJpaRepository;

    @Autowired
    private CategoryJpaRepository categoryJpaRepository;

    @Autowired
    private ProductJpaRepository productJpaRepository;

    @Autowired
    private UserJpaRepository userJpaRepository;

    @Autowired
    private PasswordHashingService passwordHashingService;

    @Autowired
    private SearchSyncJobJdbcRepository jobRepository;

    @Autowired
    private SearchSyncWorker syncWorker;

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
        for (UUID id : brandIds) {
            jdbcTemplate.update("DELETE FROM search_sync_jobs WHERE entity_type = 'BRAND' AND entity_id = ?", id);
        }
        for (UUID id : categoryIds) {
            jdbcTemplate.update("DELETE FROM search_sync_jobs WHERE entity_type = 'CATEGORY' AND entity_id = ?", id);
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
        productIds.clear();
        brandIds.clear();
        categoryIds.clear();
        userIds.clear();
    }

    @Test
    void brandRenameCoalescesJobsRebuildsSearchVectorInBatchesAndSupportsAdminPagination() {
        UserEntity admin = saveUser("sync.admin@retailhigh.in", UserRole.ADMIN, "AdminPass#2026!");
        UserEntity staff = saveUser("sync.cust@retailhigh.in", UserRole.CUSTOMER, "CustPass#2026!");
        String adminToken = login(admin.getEmail(), "AdminPass#2026!");
        String custToken = login(staff.getEmail(), "CustPass#2026!");

        CategoryEntity cat = saveCategory("Tea & Coffee", "sync-tea-coffee");
        BrandEntity brand = saveBrand("OldTeaBrand", "sync-old-tea");

        List<ProductEntity> products = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            products.add(saveProduct("SKU-SYNC-" + i, "Gold Masala Chai " + i, brand.getId(), cat.getId()));
        }

        // Rename brand twice rapidly -> coalesces into single pending job
        restTestClient.patch()
                .uri("/api/v1/brands/" + brand.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"MidTeaBrand\"}")
                .exchange()
                .expectStatus().isOk();

        restTestClient.patch()
                .uri("/api/v1/brands/" + brand.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"TataAgniBrand\"}")
                .exchange()
                .expectStatus().isOk();

        Integer pendingCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM search_sync_jobs WHERE entity_type = 'BRAND' AND entity_id = ? AND status = 'pending'",
                Integer.class,
                brand.getId()
        );
        assertThat(pendingCount).isEqualTo(1);

        // Claim and process with small batchSize=2 to exercise multi-batch checkpointing
        Optional<SearchSyncJobRow> claimed = jobRepository.claimNextJob("worker-batch-test", 60);
        assertThat(claimed).isPresent();

        // While running, rename category too and rename brand again (enqueues follow-up pending without touching running)
        restTestClient.patch()
                .uri("/api/v1/brands/" + brand.getId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"TataPremiumBrand\"}")
                .exchange()
                .expectStatus().isOk();

        Integer runningWhilePending = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM search_sync_jobs WHERE entity_type = 'BRAND' AND entity_id = ?",
                Integer.class,
                brand.getId()
        );
        assertThat(runningWhilePending).isEqualTo(2);

        // Another worker cannot claim the follow-up pending job while first job is still running
        Optional<SearchSyncJobRow> blockedClaim = jobRepository.claimNextJob("worker-other", 60);
        assertThat(blockedClaim).isEmpty();

        // Finish claimed job in batches of 2 (5 products -> batches of 2, 2, 1)
        syncWorker.processClaimedJob(claimed.get(), "worker-batch-test", 2);

        // Now claim and process the follow-up pending job
        assertThat(syncWorker.pollAndProcessOnce("worker-batch-test")).isTrue();

        for (ProductEntity p : products) {
            String sv = jdbcTemplate.queryForObject(
                    "SELECT search_vector::text FROM products WHERE id = ?",
                    String.class,
                    p.getId()
            );
            assertThat(sv).contains("tatapremiumbrand");
        }

        // Non-admin blocked from /api/v1/admin/search-sync-jobs -> 403
        restTestClient.get()
                .uri("/api/v1/admin/search-sync-jobs")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("FORBIDDEN");

        // Admin paginates search-sync-jobs (limit=1 across both completed brand jobs)
        byte[] page1 = restTestClient.get()
                .uri("/api/v1/admin/search-sync-jobs?status=completed&entity_type=BRAND&sort=created_at_desc&limit=1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items.length()").isEqualTo(1)
                .jsonPath("$.has_next").isEqualTo(true)
                .returnResult()
                .getResponseBody();

        String cursor = jsonMapper.readTree(page1).get("next_cursor").asString();
        restTestClient.get()
                .uri("/api/v1/admin/search-sync-jobs?status=completed&entity_type=BRAND&sort=created_at_desc&limit=1&cursor=" + cursor)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items.length()").isEqualTo(1);

        // Fixed-direction sort rejects contradictory dir -> 400 VALIDATION_ERROR (AUD-03)
        restTestClient.get()
                .uri("/api/v1/admin/search-sync-jobs?sort=created_at_desc&dir=asc")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");
    }

    @Test
    void expiredLeaseRecoveryFencingRollbackAndPoisonSweepWorkDeterministically() {
        CategoryEntity cat = saveCategory("Spices", "fence-spices");
        BrandEntity brand = saveBrand("FenceInitialBrand", "fence-brand");
        ProductEntity p1 = saveProduct("SKU-FENCE-1", "Turmeric Powder", brand.getId(), cat.getId());

        // Update brand name directly without firing trigger? No, trigger fires cleanly:
        jdbcTemplate.update("UPDATE brands SET name = 'FenceNewBrand' WHERE id = ?", brand.getId());

        SearchSyncJobRow claimedA = jobRepository.claimNextJob("worker-A", 60).orElseThrow();
        assertThat(claimedA.attempts()).isEqualTo(1);

        // Simulate worker-A lease expiration in database (clock_timestamp() > lease_expires_at)
        jdbcTemplate.update(
                "UPDATE search_sync_jobs SET lease_expires_at = clock_timestamp() - interval '5 seconds' WHERE id = ?",
                claimedA.id()
        );

        // Stale heartbeat from worker-A fails with LeaseLostException
        assertThatThrownBy(() -> jobRepository.renewHeartbeat(claimedA.id(), "worker-A", 60))
                .isInstanceOf(LeaseLostException.class);

        // Stale batch from worker-A MUST throw LeaseLostException AND roll back search_vector update on p1!
        assertThatThrownBy(() -> jobRepository.processBatchAndFence(claimedA, "worker-A", 1000, 60))
                .isInstanceOf(LeaseLostException.class);

        String svAfterRollback = jdbcTemplate.queryForObject(
                "SELECT search_vector::text FROM products WHERE id = ?",
                String.class,
                p1.getId()
        );
        assertThat(svAfterRollback).contains("fenceinitialbrand").doesNotContain("fencenewbrand");

        // Worker-B atomically reclaims the expired lease (attempts increments to 2)
        SearchSyncJobRow reclaimedB = jobRepository.claimNextJob("worker-B", 60).orElseThrow();
        assertThat(reclaimedB.id()).isEqualTo(claimedA.id());
        assertThat(reclaimedB.attempts()).isEqualTo(2);
        assertThat(reclaimedB.leaseOwner()).isEqualTo("worker-B");

        // Worker-B processes and completes cleanly
        syncWorker.processClaimedJob(reclaimedB, "worker-B", 1000);
        String svUpdated = jdbcTemplate.queryForObject(
                "SELECT search_vector::text FROM products WHERE id = ?",
                String.class,
                p1.getId()
        );
        assertThat(svUpdated).contains("fencenewbrand");

        // Test transient failure retry backoff & poison sweep (attempts = 5)
        UUID poisonJobId = UuidV7Generator.generate();
        jdbcTemplate.update(
                """
                INSERT INTO search_sync_jobs (
                    id, entity_type, entity_id, status, attempts, max_attempts,
                    lease_owner, lease_expires_at, next_retry_at, created_at, updated_at
                )
                VALUES (?, 'CATEGORY', ?, 'running', 5, 5, 'dead-worker',
                        clock_timestamp() - interval '10 seconds', clock_timestamp(), clock_timestamp(), clock_timestamp())
                """,
                poisonJobId,
                cat.getId()
        );

        int swept = jobRepository.sweepExpiredPoisonJobs();
        assertThat(swept).isGreaterThanOrEqualTo(1);

        Map<String, Object> poisonRow = jdbcTemplate.queryForMap(
                "SELECT status, lease_owner, lease_expires_at FROM search_sync_jobs WHERE id = ?",
                poisonJobId
        );
        assertThat(poisonRow.get("status")).isEqualTo("failed");
        assertThat(poisonRow.get("lease_owner")).isNull();
        assertThat(poisonRow.get("lease_expires_at")).isNull();

        // Test transient failure release -> pending with exponential backoff & clears lease
        UUID retryJobId = UuidV7Generator.generate();
        jdbcTemplate.update(
                """
                INSERT INTO search_sync_jobs (
                    id, entity_type, entity_id, status, attempts, max_attempts,
                    last_processed_product_id, lease_owner, lease_expires_at, next_retry_at, created_at, updated_at
                )
                VALUES (?, 'CATEGORY', ?, 'running', 2, 5, ?, 'worker-retry',
                        clock_timestamp() + interval '60 seconds', clock_timestamp(), clock_timestamp(), clock_timestamp())
                """,
                retryJobId,
                cat.getId(),
                p1.getId()
        );
        // Simulate a coalesced pending job created while running
        jdbcTemplate.update("UPDATE categories SET name = 'Spices & Masalas' WHERE id = ?", cat.getId());

        jobRepository.releaseAfterFailure(retryJobId, "CATEGORY", cat.getId(), "worker-retry", 2, 5, "transient failure");
        Map<String, Object> retryRow = jdbcTemplate.queryForMap(
                "SELECT status, lease_owner, lease_expires_at, last_processed_product_id, last_error, (next_retry_at > clock_timestamp() + interval '50 seconds') AS backoff_ok FROM search_sync_jobs WHERE id = ?",
                retryJobId
        );
        assertThat(retryRow.get("status")).isEqualTo("pending");
        assertThat(retryRow.get("lease_owner")).isNull();
        assertThat(retryRow.get("lease_expires_at")).isNull();
        assertThat(retryRow.get("last_processed_product_id")).isNull();
        assertThat(retryRow.get("last_error")).isEqualTo("transient failure");
        assertThat(retryRow.get("backoff_ok")).isEqualTo(true);

        // Stale worker calling releaseAfterFailure must NOT delete a coalesced pending job owned by another running lease (AUD-02)
        UUID activeBrandJobId = UuidV7Generator.generate();
        jdbcTemplate.update(
                """
                INSERT INTO search_sync_jobs (
                    id, entity_type, entity_id, status, attempts, max_attempts,
                    lease_owner, lease_expires_at, next_retry_at, created_at, updated_at
                )
                VALUES (?, 'BRAND', ?, 'running', 1, 5, 'worker-current',
                        clock_timestamp() + interval '60 seconds', clock_timestamp(), clock_timestamp(), clock_timestamp())
                """,
                activeBrandJobId,
                brand.getId()
        );
        jdbcTemplate.update("UPDATE brands SET name = 'FenceFinalBrand' WHERE id = ?", brand.getId());
        Integer pendingBeforeStaleRelease = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM search_sync_jobs WHERE entity_type = 'BRAND' AND entity_id = ? AND status = 'pending'",
                Integer.class,
                brand.getId()
        );
        assertThat(pendingBeforeStaleRelease).isEqualTo(1);

        jobRepository.releaseAfterFailure(
                activeBrandJobId,
                "BRAND",
                brand.getId(),
                "stale-worker-not-owner",
                1,
                5,
                "stale failure"
        );

        Integer pendingAfterStaleRelease = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM search_sync_jobs WHERE entity_type = 'BRAND' AND entity_id = ? AND status = 'pending'",
                Integer.class,
                brand.getId()
        );
        String ownerStatus = jdbcTemplate.queryForObject(
                "SELECT status || ':' || lease_owner FROM search_sync_jobs WHERE id = ?",
                String.class,
                activeBrandJobId
        );
        assertThat(pendingAfterStaleRelease).isEqualTo(1);
        assertThat(ownerStatus).isEqualTo("running:worker-current");
    }

    private UserEntity saveUser(String email, UserRole role, String pass) {
        UserEntity u = userJpaRepository.saveAndFlush(
                new UserEntity(email, email, passwordHashingService.hash(pass), role, null)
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

    private ProductEntity saveProduct(String sku, String name, UUID brandId, UUID categoryId) {
        ProductEntity p = productJpaRepository.saveAndFlush(new ProductEntity(
                sku, null, name, "Desc", brandId, categoryId, 10000, 9000, (short) 500, "1 kg", BigDecimal.ONE, true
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
