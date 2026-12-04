package com.retailhigh;

import com.retailhigh.entity.StoreEntity;
import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.exception.InvalidCredentialsException;
import com.retailhigh.repository.jpa.StoreJpaRepository;
import com.retailhigh.repository.jpa.UserJpaRepository;
import com.retailhigh.security.JwtService;
import com.retailhigh.security.PasswordHashingService;
import com.retailhigh.security.RefreshTokenGenerator;
import com.retailhigh.service.auth.AccessTokenClaims;
import com.retailhigh.service.auth.AuthService;
import com.retailhigh.service.auth.AuthTokenResult;
import com.retailhigh.service.auth.RefreshResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class AuthServiceIntegrationTests {

    @Autowired
    private AuthService authService;

    @Autowired
    private StoreJpaRepository storeJpaRepository;

    @Autowired
    private UserJpaRepository userJpaRepository;

    @Autowired
    private PasswordHashingService passwordHashingService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private RefreshTokenGenerator refreshTokenGenerator;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
    void loginIssuesJwtAndStoresOnlySha256HashOfRefreshToken() {
        StoreEntity store = createTestStore("BLR-AUTH-01");
        UserEntity staff = createTestUser(
                "Staff.Auth@RetailHigh.in",
                "Staff Auth",
                "StrongPass#2026!",
                UserRole.STAFF,
                store.getId(),
                true
        );

        AuthTokenResult result = authService.login("  staff.auth@retailhigh.in  ", "StrongPass#2026!");
        assertThat(result.tokenType()).isEqualTo("Bearer");
        assertThat(result.expiresInSeconds()).isEqualTo(900L);
        assertThat(result.refreshToken()).startsWith("refresh_");
        assertThat(result.user().id()).isEqualTo(staff.getId());
        assertThat(result.user().role()).isEqualTo(UserRole.STAFF);
        assertThat(result.user().storeId()).isEqualTo(store.getId());

        AccessTokenClaims claims = jwtService.parseAndValidateAccessToken(result.accessToken());
        assertThat(claims.userId()).isEqualTo(staff.getId());
        assertThat(claims.role()).isEqualTo(UserRole.STAFF);
        assertThat(claims.storeId()).isEqualTo(store.getId());
        assertThat(claims.tokenVersion()).isEqualTo(1L);

        String expectedHash = refreshTokenGenerator.sha256Hex(result.refreshToken());
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT token_hash, revoked_at, revocation_reason FROM refresh_token_sessions WHERE user_id = ?",
                staff.getId()
        );
        assertThat(row.get("token_hash")).isEqualTo(expectedHash);
        assertThat(row.get("token_hash")).isNotEqualTo(result.refreshToken());
        assertThat(row.get("revoked_at")).isNull();
        assertThat(row.get("revocation_reason")).isNull();

        assertThatThrownBy(() -> authService.login("staff.auth@retailhigh.in", "WrongPass"))
                .isInstanceOf(InvalidCredentialsException.class);

        UserEntity inactiveUser = createTestUser(
                "inactive@retailhigh.in",
                "Inactive User",
                "StrongPass#2026!",
                UserRole.CUSTOMER,
                null,
                false
        );
        assertThatThrownBy(() -> authService.login(inactiveUser.getEmail(), "StrongPass#2026!"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void rotationMarksPreviousTokenRotatedAndReplayRevokesEntireFamilyCleanly() {
        UserEntity admin = createTestUser(
                "admin.rotate@retailhigh.in",
                "Admin Rotate",
                "StrongPass#2026!",
                UserRole.ADMIN,
                null,
                true
        );

        AuthTokenResult loginResult = authService.login(admin.getEmail(), "StrongPass#2026!");
        String token1 = loginResult.refreshToken();
        String hash1 = refreshTokenGenerator.sha256Hex(token1);

        RefreshResult rotateOutcome = authService.rotateRefreshToken(token1);
        assertThat(rotateOutcome).isInstanceOf(RefreshResult.Rotated.class);
        String token2 = ((RefreshResult.Rotated) rotateOutcome).tokens().refreshToken();
        String hash2 = refreshTokenGenerator.sha256Hex(token2);
        assertThat(token2).isNotEqualTo(token1);

        Map<String, Object> row1 = jdbcTemplate.queryForMap(
                "SELECT family_id, revoked_at, revocation_reason, replaced_by_jti, last_used_at FROM refresh_token_sessions WHERE token_hash = ?",
                hash1
        );
        Map<String, Object> row2 = jdbcTemplate.queryForMap(
                "SELECT family_id, jti, revoked_at FROM refresh_token_sessions WHERE token_hash = ?",
                hash2
        );
        assertThat(row1.get("family_id")).isEqualTo(row2.get("family_id"));
        assertThat(row1.get("revoked_at")).isNotNull();
        assertThat(row1.get("revocation_reason")).isEqualTo("ROTATED");
        assertThat(row1.get("replaced_by_jti")).isEqualTo(row2.get("jti"));
        assertThat(row1.get("last_used_at")).isNotNull();
        assertThat(row2.get("revoked_at")).isNull();

        // Replay token1 -> commits REPLAY_DETECTED across the entire family
        RefreshResult replayOutcome = authService.rotateRefreshToken(token1);
        assertThat(replayOutcome).isInstanceOf(RefreshResult.ReplayDetected.class);

        Map<String, Object> row2AfterReplay = jdbcTemplate.queryForMap(
                "SELECT revoked_at, revocation_reason FROM refresh_token_sessions WHERE token_hash = ?",
                hash2
        );
        assertThat(row2AfterReplay.get("revoked_at")).isNotNull();
        assertThat(row2AfterReplay.get("revocation_reason")).isEqualTo("REPLAY_DETECTED");

        // Subsequent use of token2 is also rejected as ReplayDetected
        assertThat(authService.rotateRefreshToken(token2)).isInstanceOf(RefreshResult.ReplayDetected.class);
    }

    @Test
    void expiredOrDeactivatedUserReturnsInvalidTokenAndLogoutIsIdempotent() {
        UserEntity customer = createTestUser(
                "cust.logout@retailhigh.in",
                "Customer Logout",
                "StrongPass#2026!",
                UserRole.CUSTOMER,
                null,
                true
        );

        AuthTokenResult sessionA = authService.login(customer.getEmail(), "StrongPass#2026!");
        AuthTokenResult sessionB = authService.login(customer.getEmail(), "StrongPass#2026!");

        // Single-session logout revokes only sessionA, leaves sessionB active, and is idempotent
        authService.logout(sessionA.refreshToken());
        authService.logout(sessionA.refreshToken());
        authService.logout("refresh_" + "a".repeat(43));
        authService.logout("malformed-token");

        String hashA = refreshTokenGenerator.sha256Hex(sessionA.refreshToken());
        String hashB = refreshTokenGenerator.sha256Hex(sessionB.refreshToken());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT revocation_reason FROM refresh_token_sessions WHERE token_hash = ?",
                String.class,
                hashA
        )).isEqualTo("LOGOUT");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT revoked_at FROM refresh_token_sessions WHERE token_hash = ?",
                Object.class,
                hashB
        )).isNull();

        // Expired token returns InvalidToken without revoking
        jdbcTemplate.update(
                "UPDATE refresh_token_sessions SET expires_at = clock_timestamp() - interval '1 minute' WHERE token_hash = ?",
                hashB
        );
        assertThat(authService.rotateRefreshToken(sessionB.refreshToken()))
                .isInstanceOf(RefreshResult.InvalidToken.class);
        authService.logout(sessionB.refreshToken());

        // New login then logoutAllSessions increments token_version and revokes all active sessions
        AuthTokenResult sessionC = authService.login(customer.getEmail(), "StrongPass#2026!");
        authService.logoutAllSessions(customer.getId());

        Long updatedVersion = jdbcTemplate.queryForObject(
                "SELECT token_version FROM users WHERE id = ?",
                Long.class,
                customer.getId()
        );
        assertThat(updatedVersion).isEqualTo(2L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT revocation_reason FROM refresh_token_sessions WHERE token_hash = ?",
                String.class,
                refreshTokenGenerator.sha256Hex(sessionC.refreshToken())
        )).isEqualTo("LOGOUT_ALL");
    }

    private StoreEntity createTestStore(String code) {
        StoreEntity store = storeJpaRepository.saveAndFlush(new StoreEntity(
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
        ));
        createdStoreIds.add(store.getId());
        return store;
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
