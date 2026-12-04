package com.retailhigh;

import com.retailhigh.common.UuidV7Generator;
import com.retailhigh.entity.StoreEntity;
import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.repository.jpa.StoreJpaRepository;
import com.retailhigh.repository.jpa.UserJpaRepository;
import jakarta.persistence.EntityManagerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class AuthSchemaAndJpaIntegrationTests {

    @Autowired
    private Flyway flyway;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private StoreJpaRepository storeJpaRepository;

    @Autowired
    private UserJpaRepository userJpaRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void flywayAppliedBothMigrationsAndHibernateValidatedSchema() {
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(Arrays.stream(flyway.info().applied())
                .map(info -> info.getVersion().getVersion()))
                .contains("1", "2");

        assertThat(entityManagerFactory.getMetamodel().entity(StoreEntity.class)).isNotNull();
        assertThat(entityManagerFactory.getMetamodel().entity(UserEntity.class)).isNotNull();
    }

    @Test
    @Transactional
    void persistsAndQueriesStoreAndUsersWithUuidV7AcrossAllowedRoles() {
        StoreEntity store = new StoreEntity(
                "BLR-001",
                "Retailhigh Indiranagar",
                "+919876543210",
                "blr001@retailhigh.in",
                "100 Feet Road",
                "HAL 2nd Stage",
                "Near CMH Road",
                "Indiranagar",
                "Bengaluru",
                "Bengaluru Urban",
                "Karnataka",
                "560038"
        );
        assertThat(store.getId()).isNotNull();
        assertThat(store.getId().version()).isEqualTo(7);
        assertThat(store.getId().variant()).isEqualTo(2);
        assertThat(store.isNew()).isTrue();

        StoreEntity savedStore = storeJpaRepository.saveAndFlush(store);
        assertThat(savedStore.isNew()).isFalse();
        assertThat(storeJpaRepository.existsByIdAndActiveTrue(savedStore.getId())).isTrue();
        assertThat(storeJpaRepository.findByCode("BLR-001")).isPresent();

        UserEntity admin = new UserEntity(
                "admin@retailhigh.in",
                "Test Admin",
                "$argon2id$v=19$m=65536,t=3,p=1$dummy$hash",
                UserRole.ADMIN,
                null
        );
        UserEntity manager = new UserEntity(
                "manager@retailhigh.in",
                "Store Manager",
                "$argon2id$v=19$m=65536,t=3,p=1$dummy$hash",
                UserRole.STORE_MANAGER,
                savedStore.getId()
        );
        UserEntity staff = new UserEntity(
                "staff@retailhigh.in",
                "Counter Staff",
                "$argon2id$v=19$m=65536,t=3,p=1$dummy$hash",
                UserRole.STAFF,
                savedStore.getId()
        );
        UserEntity customer = new UserEntity(
                "customer@retailhigh.in",
                "Shopper",
                "$argon2id$v=19$m=65536,t=3,p=1$dummy$hash",
                UserRole.CUSTOMER,
                null
        );

        assertThat(admin.getId().version()).isEqualTo(7);
        assertThat(staff.getId().version()).isEqualTo(7);

        userJpaRepository.saveAllAndFlush(List.of(admin, manager, staff, customer));

        assertThat(userJpaRepository.existsByRole(UserRole.ADMIN)).isTrue();
        assertThat(userJpaRepository.findByEmailIgnoreCase("STAFF@RETAILHIGH.IN"))
                .isPresent()
                .get()
                .satisfies(found -> {
                    assertThat(found.getRole()).isEqualTo(UserRole.STAFF);
                    assertThat(found.getStoreId()).isEqualTo(savedStore.getId());
                });
    }

    @Test
    void enforcesStorePincodeAndUserRoleAndCitextAndRefreshConstraintsInPostgres() {
        StoreEntity store = storeJpaRepository.saveAndFlush(new StoreEntity(
                "MUM-001",
                "Retailhigh Bandra",
                "+919820000001",
                null,
                "Hill Road",
                null,
                null,
                "Bandra West",
                "Mumbai",
                "Mumbai Suburban",
                "Maharashtra",
                "400050"
        ));
        UUID storeId = store.getId();
        UUID staffId = UuidV7Generator.generate();

        try {
            // Invalid Indian pincode starting with 0
            assertThatThrownBy(() -> jdbcTemplate.update(
                    """
                    INSERT INTO stores (id, code, name, phone, address_line1, locality, city, district, state, pincode)
                    VALUES (?, 'BAD-PIN', 'Bad Pin', '+911111111111', 'Road 1', 'Loc', 'City', 'Dist', 'State', '012345')
                    """,
                    UuidV7Generator.generate()
            )).isInstanceOf(DataIntegrityViolationException.class);

            // Global roles (ADMIN, CUSTOMER) must have NULL store_id
            assertThatThrownBy(() -> jdbcTemplate.update(
                    """
                    INSERT INTO users (id, email, full_name, password_hash, role, store_id)
                    VALUES (?, 'badadmin@retailhigh.in', 'Bad Admin', 'hash', 'ADMIN', ?)
                    """,
                    UuidV7Generator.generate(),
                    storeId
            )).isInstanceOf(DataIntegrityViolationException.class);

            assertThatThrownBy(() -> jdbcTemplate.update(
                    """
                    INSERT INTO users (id, email, full_name, password_hash, role, store_id)
                    VALUES (?, 'badcust@retailhigh.in', 'Bad Cust', 'hash', 'CUSTOMER', ?)
                    """,
                    UuidV7Generator.generate(),
                    storeId
            )).isInstanceOf(DataIntegrityViolationException.class);

            // Legacy STORE_STAFF role must be rejected
            assertThatThrownBy(() -> jdbcTemplate.update(
                    """
                    INSERT INTO users (id, email, full_name, password_hash, role, store_id)
                    VALUES (?, 'legacy@retailhigh.in', 'Legacy', 'hash', 'STORE_STAFF', ?)
                    """,
                    UuidV7Generator.generate(),
                    storeId
            )).isInstanceOf(DataIntegrityViolationException.class);

            // CITEXT email uniqueness (case-insensitive)
            jdbcTemplate.update(
                    """
                    INSERT INTO users (id, email, full_name, password_hash, role, store_id)
                    VALUES (?, 'Staff.One@RetailHigh.in', 'Staff One', 'hash', 'STAFF', ?)
                    """,
                    staffId,
                    storeId
            );
            assertThatThrownBy(() -> jdbcTemplate.update(
                    """
                    INSERT INTO users (id, email, full_name, password_hash, role, store_id)
                    VALUES (?, 'staff.one@retailhigh.in', 'Staff Duplicate', 'hash', 'STAFF', ?)
                    """,
                    UuidV7Generator.generate(),
                    storeId
            )).isInstanceOf(DataIntegrityViolationException.class);

            // Refresh token SHA-256 hex and revocation consistency constraints
            Instant expiresAt = Instant.now().plus(7, ChronoUnit.DAYS);
            assertThatThrownBy(() -> jdbcTemplate.update(
                    """
                    INSERT INTO refresh_token_sessions (id, user_id, family_id, jti, token_hash, expires_at)
                    VALUES (?, ?, ?, ?, 'not-a-64-char-hex-hash', ?)
                    """,
                    UuidV7Generator.generate(),
                    staffId,
                    UuidV7Generator.generate(),
                    UuidV7Generator.generate(),
                    Timestamp.from(expiresAt)
            )).isInstanceOf(DataIntegrityViolationException.class);

            String validHexHash = "a".repeat(64);
            assertThatThrownBy(() -> jdbcTemplate.update(
                    """
                    INSERT INTO refresh_token_sessions (id, user_id, family_id, jti, token_hash, expires_at, revoked_at, revocation_reason)
                    VALUES (?, ?, ?, ?, ?, ?, now(), NULL)
                    """,
                    UuidV7Generator.generate(),
                    staffId,
                    UuidV7Generator.generate(),
                    UuidV7Generator.generate(),
                    validHexHash,
                    Timestamp.from(expiresAt)
            )).isInstanceOf(DataIntegrityViolationException.class);

            assertThatThrownBy(() -> jdbcTemplate.update(
                    """
                    INSERT INTO refresh_token_sessions (id, user_id, family_id, jti, token_hash, expires_at, revoked_at, revocation_reason)
                    VALUES (?, ?, ?, ?, ?, ?, NULL, 'LOGOUT')
                    """,
                    UuidV7Generator.generate(),
                    staffId,
                    UuidV7Generator.generate(),
                    UuidV7Generator.generate(),
                    validHexHash,
                    Timestamp.from(expiresAt)
            )).isInstanceOf(DataIntegrityViolationException.class);

            UUID sessionId = UuidV7Generator.generate();
            int inserted = jdbcTemplate.update(
                    """
                    INSERT INTO refresh_token_sessions (id, user_id, family_id, jti, token_hash, expires_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """,
                    sessionId,
                    staffId,
                    UuidV7Generator.generate(),
                    UuidV7Generator.generate(),
                    validHexHash,
                    Timestamp.from(expiresAt)
            );
            assertThat(inserted).isEqualTo(1);

            // Deleting user cascades to refresh_token_sessions
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", staffId);
            Integer remainingSessions = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM refresh_token_sessions WHERE id = ?",
                    Integer.class,
                    sessionId
            );
            assertThat(remainingSessions).isZero();
        } finally {
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", staffId);
            jdbcTemplate.update("DELETE FROM stores WHERE id = ?", storeId);
        }
    }
}
