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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class StoreControllerIntegrationTests {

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

    private final List<UUID> userIds = new ArrayList<>();
    private final List<UUID> storeIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (UUID id : userIds) {
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", id);
        }
        for (UUID id : storeIds) {
            jdbcTemplate.update("DELETE FROM stores WHERE id = ?", id);
        }
        userIds.clear();
        storeIds.clear();
    }

    @Test
    void adminCrudListPaginationValidationAndDeactivationPropagationWork() {
        saveUser("store.admin@retailhigh.in", UserRole.ADMIN, null, "AdminPass#2026!");
        saveUser("store.cust@retailhigh.in", UserRole.CUSTOMER, null, "CustPass#2026!");

        String adminToken = login("store.admin@retailhigh.in", "AdminPass#2026!");
        String custToken = login("store.cust@retailhigh.in", "CustPass#2026!");

        // Create 3 stores
        UUID s1 = createStore(adminToken, "BLR-STR-01", "Alpha Mart", "Bengaluru", "560038", true);
        UUID s2 = createStore(adminToken, "BLR-STR-02", "Beta Superstore", "Bengaluru", "560001", true);
        UUID s3 = createStore(adminToken, "MUM-STR-03", "Gamma Bazaar", "Mumbai", "400001", false);

        // Duplicate code -> 409 DUPLICATE_STORE_CODE
        restTestClient.post()
                .uri("/api/v1/stores")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "code": "BLR-STR-01",
                          "name": "Duplicate",
                          "phone": "+918011112222",
                          "address_line1": "Road 1",
                          "locality": "Koramangala",
                          "city": "Bengaluru",
                          "district": "Bengaluru Urban",
                          "state": "Karnataka",
                          "pincode": "560034"
                        }
                        """)
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("DUPLICATE_STORE_CODE");

        // Invalid Indian pincode (starts with 0) -> 400 VALIDATION_ERROR
        restTestClient.post()
                .uri("/api/v1/stores")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "code": "BLR-BAD-PIN",
                          "name": "Bad Pincode Store",
                          "phone": "+918011112222",
                          "address_line1": "Road 1",
                          "locality": "Koramangala",
                          "city": "Bengaluru",
                          "district": "Bengaluru Urban",
                          "state": "Karnataka",
                          "pincode": "060034"
                        }
                        """)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        // Paginate stores (limit=2, filtered by city=Bengaluru)
        List<UUID> blrStores = collectAllStoreIds(adminToken, "/api/v1/stores?city=bengaluru&sort=name_asc&limit=1");
        assertThat(blrStores).contains(s1, s2).doesNotContain(s3);

        // Filter active_only=false returns s3
        List<UUID> inactiveStores = collectAllStoreIds(adminToken, "/api/v1/stores?active_only=false&q=Gamma&limit=10");
        assertThat(inactiveStores).containsExactly(s3);

        // GET /{storeId}
        restTestClient.get()
                .uri("/api/v1/stores/" + s1)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo("BLR-STR-01")
                .jsonPath("$.pincode").isEqualTo("560038")
                .jsonPath("$.is_active").isEqualTo(true);

        // GET unknown store -> 404
        restTestClient.get()
                .uri("/api/v1/stores/" + UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_NOT_FOUND");

        // Assign a manager to s1 and verify active access, then deactivate s1 and verify STORE_INACTIVE
        saveUser("store.mgr@retailhigh.in", UserRole.STORE_MANAGER, s1, "MgrPass#2026!");
        String mgrToken = login("store.mgr@retailhigh.in", "MgrPass#2026!");

        // Non-ADMIN denied on all /api/v1/stores endpoints
        restTestClient.get()
                .uri("/api/v1/stores")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + mgrToken)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("FORBIDDEN");

        restTestClient.post()
                .uri("/api/v1/stores")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{}")
                .exchange()
                .expectStatus().isForbidden();

        // PATCH s1: update name, clear email, set is_active=false
        restTestClient.patch()
                .uri("/api/v1/stores/" + s1)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"Alpha Mart Closed\",\"email\":null,\"is_active\":false}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.name").isEqualTo("Alpha Mart Closed")
                .jsonPath("$.email").isEmpty()
                .jsonPath("$.is_active").isEqualTo(false);

        // Empty PATCH -> 400 VALIDATION_ERROR
        restTestClient.patch()
                .uri("/api/v1/stores/" + s1)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("VALIDATION_ERROR");

        // Assigned manager now gets 403 STORE_INACTIVE on inventory
        restTestClient.get()
                .uri("/api/v1/inventory")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + mgrToken)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error_code").isEqualTo("STORE_INACTIVE");
    }

    private UUID createStore(String token, String code, String name, String city, String pincode, boolean active) {
        byte[] body = restTestClient.post()
                .uri("/api/v1/stores")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {
                          "code": "%s",
                          "name": "%s",
                          "phone": "+918041234567",
                          "email": "ops@retailhigh.in",
                          "address_line1": "Main Road",
                          "locality": "Central",
                          "city": "%s",
                          "district": "%s",
                          "state": "Karnataka",
                          "pincode": "%s",
                          "is_active": %s
                        }
                        """.formatted(code, name, city, city, pincode, active))
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().exists(HttpHeaders.LOCATION)
                .expectBody()
                .returnResult()
                .getResponseBody();
        UUID id = UUID.fromString(jsonMapper.readTree(body).get("id").asString());
        storeIds.add(id);
        return id;
    }

    private List<UUID> collectAllStoreIds(String token, String baseUri) {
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

    private void saveUser(String email, UserRole role, UUID storeId, String pass) {
        UserEntity u = userJpaRepository.saveAndFlush(
                new UserEntity(email, email, passwordHashingService.hash(pass), role, storeId)
        );
        userIds.add(u.getId());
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
