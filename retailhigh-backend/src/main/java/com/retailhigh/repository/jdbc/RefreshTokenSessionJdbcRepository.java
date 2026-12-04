package com.retailhigh.repository.jdbc;

import com.retailhigh.entity.UserRole;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class RefreshTokenSessionJdbcRepository {

    private static final RowMapper<RefreshTokenSessionRow> SESSION_ROW_MAPPER = (rs, rowNum) -> {
        Timestamp revokedTs = rs.getTimestamp("revoked_at");
        Instant revokedAt = revokedTs != null ? revokedTs.toInstant() : null;
        return new RefreshTokenSessionRow(
                rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class),
                rs.getObject("family_id", UUID.class),
                rs.getObject("jti", UUID.class),
                rs.getTimestamp("expires_at").toInstant(),
                revokedAt,
                rs.getString("revocation_reason"),
                rs.getBoolean("expired"),
                rs.getString("email"),
                rs.getString("full_name"),
                UserRole.valueOf(rs.getString("role")),
                rs.getObject("store_id", UUID.class),
                rs.getLong("token_version"),
                rs.getBoolean("user_active")
        );
    };

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public RefreshTokenSessionJdbcRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void applyWriteTimeouts() {
        jdbcTemplate.getJdbcTemplate().execute("SET LOCAL lock_timeout = '1500ms'");
        jdbcTemplate.getJdbcTemplate().execute("SET LOCAL statement_timeout = '3000ms'");
    }

    public void insertSession(
            UUID id,
            UUID userId,
            UUID familyId,
            UUID jti,
            String tokenHash,
            int refreshTtlDays
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("userId", userId)
                .addValue("familyId", familyId)
                .addValue("jti", jti)
                .addValue("tokenHash", tokenHash)
                .addValue("ttlDays", refreshTtlDays);

        jdbcTemplate.update(
                """
                INSERT INTO refresh_token_sessions (
                    id, user_id, family_id, jti, token_hash, expires_at, created_at
                ) VALUES (
                    :id, :userId, :familyId, :jti, :tokenHash,
                    clock_timestamp() + make_interval(days => :ttlDays),
                    clock_timestamp()
                )
                """,
                params
        );
    }

    public Optional<RefreshTokenSessionRow> findByTokenHashForUpdate(String tokenHash) {
        List<RefreshTokenSessionRow> rows = jdbcTemplate.query(
                """
                SELECT
                    r.id,
                    r.user_id,
                    r.family_id,
                    r.jti,
                    r.expires_at,
                    r.revoked_at,
                    r.revocation_reason,
                    (r.expires_at <= clock_timestamp()) AS expired,
                    u.email,
                    u.full_name,
                    u.role,
                    u.store_id,
                    u.token_version,
                    u.is_active AS user_active
                FROM refresh_token_sessions r
                JOIN users u ON u.id = r.user_id
                WHERE r.token_hash = :tokenHash
                FOR UPDATE OF r
                """,
                new MapSqlParameterSource("tokenHash", tokenHash),
                SESSION_ROW_MAPPER
        );
        return rows.stream().findFirst();
    }

    public int markRotated(UUID sessionId, UUID replacedByJti) {
        return jdbcTemplate.update(
                """
                UPDATE refresh_token_sessions
                SET revoked_at = clock_timestamp(),
                    revocation_reason = 'ROTATED',
                    replaced_by_jti = :replacedByJti,
                    last_used_at = clock_timestamp()
                WHERE id = :sessionId
                  AND revoked_at IS NULL
                """,
                new MapSqlParameterSource()
                        .addValue("sessionId", sessionId)
                        .addValue("replacedByJti", replacedByJti)
        );
    }

    public int revokeFamilyOnReplay(UUID familyId) {
        return jdbcTemplate.update(
                """
                UPDATE refresh_token_sessions
                SET revoked_at = clock_timestamp(),
                    revocation_reason = 'REPLAY_DETECTED'
                WHERE family_id = :familyId
                  AND revoked_at IS NULL
                """,
                new MapSqlParameterSource("familyId", familyId)
        );
    }

    public int revokeSingleActiveSessionByHash(String tokenHash) {
        return jdbcTemplate.update(
                """
                UPDATE refresh_token_sessions
                SET revoked_at = clock_timestamp(),
                    revocation_reason = 'LOGOUT',
                    last_used_at = clock_timestamp()
                WHERE token_hash = :tokenHash
                  AND revoked_at IS NULL
                  AND expires_at > clock_timestamp()
                """,
                new MapSqlParameterSource("tokenHash", tokenHash)
        );
    }

    public int revokeAllActiveSessionsForUser(UUID userId, String reason) {
        return jdbcTemplate.update(
                """
                UPDATE refresh_token_sessions
                SET revoked_at = clock_timestamp(),
                    revocation_reason = :reason
                WHERE user_id = :userId
                  AND revoked_at IS NULL
                """,
                new MapSqlParameterSource()
                        .addValue("userId", userId)
                        .addValue("reason", reason)
        );
    }
}
