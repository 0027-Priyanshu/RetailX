package com.retailhigh;

import com.retailhigh.config.BootstrapAdminProperties;
import com.retailhigh.entity.StoreEntity;
import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.repository.jpa.StoreJpaRepository;
import com.retailhigh.repository.jpa.UserJpaRepository;
import com.retailhigh.security.PasswordHashingService;
import com.retailhigh.service.auth.AdminBootstrapRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class SecurityRbacAndAuthControllerIntegrationTests {

    @Autowired
    private RestTestClient restTestClient;

    @Autowired
    private StoreJpaRepository storeJpaRepository;

    @Autowired
    private UserJpaRepository userJpaRepository;

    @Autowired
    private PasswordHashingService passwordHashingService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private NamedParameterJdbcTemplate namedParameterJdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private JsonMapper jsonMapper;

    private final List<UUID> createdUserIds = new ArrayList<>();
    private final List<UUID> createdStoreIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (UUID userId : createdUserIds) {
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
        }
        for (UUID storeId : createdStoreIds) {
            jdbcTemplate.update("DELETE FROM stores WHERE id = ?", storeId);
        }
        createdUserIds.clear();
        createdStoreIds.clear();
    }

    @Test
    void unauthenticatedRequestsFailWith401JsonEnvelopeAndAuthLifecycleWorks() {
        restTestClient.post()
                .uri("/api/v1/admin/users")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{}")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.error_code").isEqualTo("UNAUTHORIZED")
                .jsonPath("$.timestamp").value(v -> assertThat(v.toString()).endsWith("+05:30"))
                .jsonPath("$.path").isEqualTo("/api/v1/admin/users")
                .jsonPath("$.trace_id").isNotEmpty();

        UserEntity admin = createTestUser("admin.http@retailhigh.in", "Admin HTTP", "AdminPass#2026!", UserRole.ADMIN, null, true);

        byte[] loginBytes = restTestClient.post()
                .uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"email":"admin.http@retailhigh.in","password":"AdminPass#2026!"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.access_token").isNotEmpty()
                .jsonPath("$.refresh_token").isNotEmpty()
                .jsonPath("$.token_type").isEqualTo("Bearer")
                .jsonPath("$.expires_in_seconds").isEqualTo(900)
                .jsonPath("$.user.id").isEqualTo(admin.getId().toString())
                .returnResult()
                .getResponseBody();

        JsonNode loginJson = jsonMapper.readTree(loginBytes);
        String accessToken = loginJson.get("access_token").asString();
        String refreshToken1 = loginJson.get("refresh_token").asString();

        // Refresh rotation -> 200 OK
        byte[] refreshBytes = restTestClient.post()
                .uri("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"refresh_token\":\"" + refreshToken1 + "\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.refresh_token").isNotEmpty()
                .returnResult()
                .getResponseBody();

        String refreshToken2 = jsonMapper.readTree(refreshBytes).get("refresh_token").asString();

        // Replay old refreshToken1 -> 401 TOKEN_REUSE_DETECTED + revokes refreshToken2
        restTestClient.post()
                .uri("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"refresh_token\":\"" + refreshToken1 + "\"}")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("TOKEN_REUSE_DETECTED");

        restTestClient.post()
                .uri("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"refresh_token\":\"" + refreshToken2 + "\"}")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("TOKEN_REUSE_DETECTED");

        // Logout all_sessions without access token -> 401
        restTestClient.post()
                .uri("/api/v1/auth/logout")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"all_sessions\":true}")
                .exchange()
                .expectStatus().isUnauthorized();

        // Logout all_sessions with access token -> 204 and immediate token_version invalidation
        restTestClient.post()
                .uri("/api/v1/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"all_sessions\":true}")
                .exchange()
                .expectStatus().isNoContent();

        restTestClient.post()
                .uri("/api/v1/admin/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{}")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void adminProvisioningRbacAndTokenRevocationOnRoleOrActiveChange() {
        StoreEntity store = createTestStore("BLR-SEC-01", true);
        StoreEntity inactiveStore = createTestStore("BLR-SEC-02", false);
        createTestUser("admin.prov@retailhigh.in", "Admin Prov", "AdminPass#2026!", UserRole.ADMIN, null, true);
        createTestUser("staff.prov@retailhigh.in", "Staff Prov", "StaffPass#2026!", UserRole.STAFF, store.getId(), true);

        String adminAccess = loginAndExtractAccessToken("admin.prov@retailhigh.in", "AdminPass#2026!");
        String staffAccess = loginAndExtractAccessToken("staff.prov@retailhigh.in", "StaffPass#2026!");

        // STAFF cannot call /api/v1/admin/users -> 403 FORBIDDEN
        restTestClient.post()
                .uri("/api/v1/admin/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffAccess)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "email": "blocked@retailhigh.in",
                          "full_name": "Blocked",
                          "password": "ValidPassword#1",
                          "role": "CUSTOMER"
                        }
                        """)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("FORBIDDEN");

        // ADMIN provisions a new STORE_MANAGER -> 201 Created without password_hash
        byte[] createdBytes = restTestClient.post()
                .uri("/api/v1/admin/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAccess)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "email": "manager.new@retailhigh.in",
                          "full_name": "New Manager",
                          "password": "ManagerPass#2026!",
                          "role": "STORE_MANAGER",
                          "store_id": "%s"
                        }
                        """.formatted(store.getId()))
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().exists(HttpHeaders.LOCATION)
                .expectBody()
                .jsonPath("$.email").isEqualTo("manager.new@retailhigh.in")
                .jsonPath("$.role").isEqualTo("STORE_MANAGER")
                .jsonPath("$.store_id").isEqualTo(store.getId().toString())
                .jsonPath("$.password_hash").doesNotExist()
                .returnResult()
                .getResponseBody();

        UUID managerId = UUID.fromString(jsonMapper.readTree(createdBytes).get("id").asString());
        createdUserIds.add(managerId);

        // Inactive store rejected with 422 INVALID_STORE
        restTestClient.post()
                .uri("/api/v1/admin/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAccess)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "email": "staff.inact@retailhigh.in",
                          "full_name": "Inactive Store Staff",
                          "password": "ManagerPass#2026!",
                          "role": "STAFF",
                          "store_id": "%s"
                        }
                        """.formatted(inactiveStore.getId()))
                .exchange()
                .expectStatus().isEqualTo(422)
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("INVALID_STORE");

        // Manager logs in, then Admin updates manager -> ADMIN and clears store_id, revoking manager's token
        String managerAccess = loginAndExtractAccessToken("manager.new@retailhigh.in", "ManagerPass#2026!");

        restTestClient.patch()
                .uri("/api/v1/admin/users/" + managerId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAccess)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        restTestClient.patch()
                .uri("/api/v1/admin/users/" + managerId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAccess)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"role":"ADMIN","store_id":null,"is_active":false}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.role").isEqualTo("ADMIN")
                .jsonPath("$.store_id").isEmpty()
                .jsonPath("$.is_active").isEqualTo(false)
                .jsonPath("$.token_version").isEqualTo(2);

        // Old managerAccess must immediately fail (both inactive and token_version bumped)
        restTestClient.post()
                .uri("/api/v1/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerAccess)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"all_sessions\":true}")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void bootstrapRunnerIsIdempotentWithAdvisoryLockAndValidatesProperties() throws Exception {
        assertThat(applicationContext.getBeansOfType(AdminBootstrapRunner.class)).hasSize(1);
        String currentDb = jdbcTemplate.queryForObject("SELECT current_database()", String.class);
        assertThat(currentDb).isNotEqualTo("retailhigh");

        // Invalid properties when enabled=true must fail fast
        assertThatThrownBy(() -> new BootstrapAdminProperties(true, "", "Admin", "secret"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new BootstrapAdminProperties(true, "a@rh.in", "", "secret"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new BootstrapAdminProperties(true, "a@rh.in", "Admin", ""))
                .isInstanceOf(IllegalStateException.class);

        // Disabled properties must not throw and runner must be a no-op
        BootstrapAdminProperties disabledProps = new BootstrapAdminProperties(false, "", "", "");
        AtomicInteger advisoryLockCalls = new AtomicInteger(0);
        NamedParameterJdbcTemplate trackingJdbc = new NamedParameterJdbcTemplate(jdbcTemplate) {
            @Override
            public <T> T query(String sql, SqlParameterSource paramSource, ResultSetExtractor<T> rse) {
                if (sql != null && sql.contains("pg_advisory_xact_lock")) {
                    advisoryLockCalls.incrementAndGet();
                }
                return super.query(sql, paramSource, rse);
            }
        };

        AdminBootstrapRunner disabledRunner = new AdminBootstrapRunner(
                disabledProps,
                trackingJdbc,
                userJpaRepository,
                passwordHashingService
        );
        disabledRunner.run(new DefaultApplicationArguments());
        assertThat(advisoryLockCalls.get()).isZero();
        assertThat(userJpaRepository.findAll().stream().filter(u -> u.getRole() == UserRole.ADMIN)).isEmpty();

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String primaryEmail = "bootstrap.admin." + suffix + "@retailhigh.in";
        BootstrapAdminProperties props = new BootstrapAdminProperties(
                true,
                primaryEmail,
                "Bootstrap Admin",
                "BootstrapSecret#2026!"
        );
        AdminBootstrapRunner runner = new AdminBootstrapRunner(
                props,
                trackingJdbc,
                userJpaRepository,
                passwordHashingService
        );

        // Concurrent bootstrap runners inside transactions serialize on pg_advisory_xact_lock and create exactly 1 ADMIN
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        List<Callable<Void>> tasks = List.of(
                () -> {
                    assertThat(gate.await(5, TimeUnit.SECONDS)).isTrue();
                    transactionTemplate.executeWithoutResult(status -> runner.run(new DefaultApplicationArguments()));
                    return null;
                },
                () -> {
                    assertThat(gate.await(5, TimeUnit.SECONDS)).isTrue();
                    transactionTemplate.executeWithoutResult(status -> runner.run(new DefaultApplicationArguments()));
                    return null;
                }
        );
        List<Future<Void>> futures = new ArrayList<>();
        for (Callable<Void> task : tasks) {
            futures.add(pool.submit(task));
        }
        gate.countDown();
        try {
            for (Future<Void> future : futures) {
                future.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdown();
            userJpaRepository.findAll().stream()
                    .filter(u -> u.getRole() == UserRole.ADMIN)
                    .map(UserEntity::getId)
                    .forEach(id -> {
                        if (!createdUserIds.contains(id)) {
                            createdUserIds.add(id);
                        }
                    });
        }

        List<UserEntity> adminsAfterBootstrap = userJpaRepository.findAll().stream()
                .filter(u -> u.getRole() == UserRole.ADMIN)
                .toList();
        assertThat(adminsAfterBootstrap).hasSize(1);
        UserEntity createdAdmin = adminsAfterBootstrap.getFirst();
        assertThat(createdAdmin.getEmail()).isEqualTo(primaryEmail);
        assertThat(advisoryLockCalls.get()).isEqualTo(2);

        String originalPasswordHash = createdAdmin.getPasswordHash();

        // Subsequent bootstrap run with different credentials must skip and preserve existing ADMIN & password
        AdminBootstrapRunner secondRunner = new AdminBootstrapRunner(
                new BootstrapAdminProperties(
                        true,
                        "replacement.admin." + suffix + "@retailhigh.in",
                        "Replacement Admin",
                        "DifferentSecret#2026!"
                ),
                trackingJdbc,
                userJpaRepository,
                passwordHashingService
        );
        transactionTemplate.executeWithoutResult(status -> secondRunner.run(new DefaultApplicationArguments()));

        List<UserEntity> adminsAfterSecondRun = userJpaRepository.findAll().stream()
                .filter(u -> u.getRole() == UserRole.ADMIN)
                .toList();
        assertThat(adminsAfterSecondRun).hasSize(1);
        assertThat(adminsAfterSecondRun.getFirst().getId()).isEqualTo(createdAdmin.getId());
        assertThat(adminsAfterSecondRun.getFirst().getEmail()).isEqualTo(primaryEmail);
        assertThat(adminsAfterSecondRun.getFirst().getPasswordHash()).isEqualTo(originalPasswordHash);
        assertThat(advisoryLockCalls.get()).isEqualTo(3);
    }

    private String loginAndExtractAccessToken(String email, String password) {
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

    private StoreEntity createTestStore(String code, boolean active) {
        StoreEntity store = new StoreEntity(
                code,
                "Store " + code,
                "+919876543210",
                null,
                "MG Road",
                null,
                null,
                "Central",
                "Bengaluru",
                "Bengaluru Urban",
                "Karnataka",
                "560001"
        );
        store.setActive(active);
        StoreEntity saved = storeJpaRepository.saveAndFlush(store);
        createdStoreIds.add(saved.getId());
        return saved;
    }

    private UserEntity createTestUser(
            String email,
            String fullName,
            String rawPassword,
            UserRole role,
            UUID storeId,
            boolean active
    ) {
        UserEntity user = new UserEntity(
                email,
                fullName,
                passwordHashingService.hash(rawPassword),
                role,
                storeId
        );
        user.setActive(active);
        UserEntity saved = userJpaRepository.saveAndFlush(user);
        createdUserIds.add(saved.getId());
        return saved;
    }
}
