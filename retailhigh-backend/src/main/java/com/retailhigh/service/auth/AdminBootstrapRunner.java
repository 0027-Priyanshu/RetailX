package com.retailhigh.service.auth;

import com.retailhigh.config.BootstrapAdminProperties;
import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.repository.jpa.UserJpaRepository;
import com.retailhigh.security.PasswordHashingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("!prod")
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);
    private static final long BOOTSTRAP_ADVISORY_LOCK_KEY = 7_281_940_123_456_789L;

    private final BootstrapAdminProperties properties;
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final UserJpaRepository userJpaRepository;
    private final PasswordHashingService passwordHashingService;

    public AdminBootstrapRunner(
            BootstrapAdminProperties properties,
            NamedParameterJdbcTemplate jdbcTemplate,
            UserJpaRepository userJpaRepository,
            PasswordHashingService passwordHashingService
    ) {
        this.properties = properties;
        this.jdbcTemplate = jdbcTemplate;
        this.userJpaRepository = userJpaRepository;
        this.passwordHashingService = passwordHashingService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!properties.isEnabled()) {
            return;
        }

        jdbcTemplate.query(
                "SELECT pg_advisory_xact_lock(:lockKey)",
                new MapSqlParameterSource("lockKey", BOOTSTRAP_ADVISORY_LOCK_KEY),
                rs -> null
        );

        Boolean adminExists = jdbcTemplate.getJdbcTemplate().queryForObject(
                "SELECT EXISTS (SELECT 1 FROM users WHERE role = 'ADMIN')",
                Boolean.class
        );
        if (Boolean.TRUE.equals(adminExists)) {
            log.info("Admin bootstrap skipped because an ADMIN user already exists");
            return;
        }

        String passwordHash = passwordHashingService.hash(properties.getPassword());
        UserEntity admin = new UserEntity(
                properties.getEmail().trim(),
                properties.getName().trim(),
                passwordHash,
                UserRole.ADMIN,
                null
        );
        userJpaRepository.saveAndFlush(admin);
        log.info("Bootstrapped initial ADMIN user with id={}", admin.getId());
    }
}
