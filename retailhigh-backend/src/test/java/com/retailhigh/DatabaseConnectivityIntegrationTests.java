package com.retailhigh;

import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class DatabaseConnectivityIntegrationTests {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Flyway flyway;

    @Test
    void hikariConnectionToRetailhighPostgres16Succeeds() throws SQLException {
        assertThat(dataSource).isInstanceOf(HikariDataSource.class);
        HikariDataSource hikariDataSource = (HikariDataSource) dataSource;
        assertThat(hikariDataSource.getMaximumPoolSize()).isEqualTo(10);
        assertThat(hikariDataSource.getMinimumIdle()).isEqualTo(2);
        assertThat(hikariDataSource.getConnectionTimeout()).isEqualTo(30_000L);

        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.isValid(2)).isTrue();
            assertThat(connection.isClosed()).isFalse();
        }

        String version = jdbcTemplate.queryForObject("SELECT version()", String.class);
        String currentDatabase = jdbcTemplate.queryForObject("SELECT current_database()", String.class);

        assertThat(version).startsWith("PostgreSQL 16.");
        assertThat(currentDatabase).isEqualTo("retailhigh_test");
        assertThat(currentDatabase).isNotEqualTo("retailhigh");
    }

    @Test
    void flywayIsInitializedWithMigrationLocationAndNoPendingMigrations() {
        assertThat(flyway).isNotNull();
        assertThat(Arrays.stream(flyway.getConfiguration().getLocations())
                .map(Object::toString))
                .contains("classpath:db/migration");
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(Arrays.stream(flyway.info().applied())
                .map(info -> info.getVersion().getVersion()))
                .contains("1", "2");
    }
}
