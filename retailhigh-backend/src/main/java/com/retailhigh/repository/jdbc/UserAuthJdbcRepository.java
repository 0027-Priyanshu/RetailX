package com.retailhigh.repository.jdbc;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class UserAuthJdbcRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public UserAuthJdbcRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public int incrementTokenVersion(UUID userId) {
        return jdbcTemplate.update(
                """
                UPDATE users
                SET token_version = token_version + 1,
                    updated_at = clock_timestamp()
                WHERE id = :userId
                """,
                new MapSqlParameterSource("userId", userId)
        );
    }
}
