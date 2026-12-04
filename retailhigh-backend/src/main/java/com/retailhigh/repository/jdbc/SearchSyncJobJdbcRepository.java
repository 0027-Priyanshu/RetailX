package com.retailhigh.repository.jdbc;

import com.retailhigh.common.CursorCodec;
import com.retailhigh.common.CursorCodec.CursorPayload;
import com.retailhigh.common.CursorCodec.DecodedCursor;
import com.retailhigh.config.TimeConfig;
import com.retailhigh.dto.PagedResponse;
import com.retailhigh.dto.SearchSyncJobDtos.SearchSyncJobResponse;
import com.retailhigh.exception.BadRequestException;
import com.retailhigh.exception.LeaseLostException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public class SearchSyncJobJdbcRepository {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;
    private static final Set<String> VALID_STATUSES = Set.of("pending", "running", "completed", "failed");
    private static final Set<String> VALID_ENTITY_TYPES = Set.of("BRAND", "CATEGORY");

    private final NamedParameterJdbcTemplate namedJdbcTemplate;
    private final CursorCodec cursorCodec;

    public SearchSyncJobJdbcRepository(NamedParameterJdbcTemplate namedJdbcTemplate, CursorCodec cursorCodec) {
        this.namedJdbcTemplate = namedJdbcTemplate;
        this.cursorCodec = cursorCodec;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int sweepExpiredPoisonJobs() {
        String sql = """
                UPDATE search_sync_jobs
                SET
                    status           = 'failed',
                    lease_owner      = NULL,
                    lease_expires_at = NULL,
                    last_error       = COALESCE(last_error, 'Lease expired after reaching max attempts'),
                    updated_at       = clock_timestamp()
                WHERE status = 'running'
                  AND lease_expires_at <= clock_timestamp()
                  AND attempts >= max_attempts
                """;
        return namedJdbcTemplate.update(sql, Map.of());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<SearchSyncJobRow> claimNextJob(String workerInstanceId, int leaseSeconds) {
        namedJdbcTemplate.getJdbcTemplate().execute("SELECT set_config('lock_timeout', '1500ms', true)");
        namedJdbcTemplate.getJdbcTemplate().execute("SELECT set_config('statement_timeout', '3000ms', true)");

        String sql = """
                WITH candidate AS (
                    SELECT j.id
                    FROM search_sync_jobs j
                    WHERE (
                        (
                            j.status = 'pending'
                            AND j.next_retry_at <= clock_timestamp()
                            AND NOT EXISTS (
                                SELECT 1
                                FROM search_sync_jobs r
                                WHERE r.entity_type = j.entity_type
                                  AND r.entity_id = j.entity_id
                                  AND r.status = 'running'
                            )
                        )
                        OR (j.status = 'running' AND j.lease_expires_at <= clock_timestamp())
                    )
                      AND j.attempts < j.max_attempts
                    ORDER BY j.created_at ASC
                    FOR UPDATE OF j SKIP LOCKED
                    LIMIT 1
                )
                UPDATE search_sync_jobs j
                SET
                    status           = 'running',
                    attempts         = j.attempts + 1,
                    lease_owner      = :workerInstanceId,
                    lease_expires_at = clock_timestamp() + make_interval(secs => :leaseSeconds),
                    updated_at       = clock_timestamp()
                FROM candidate
                WHERE j.id = candidate.id
                RETURNING j.id, j.entity_type, j.entity_id, j.status, j.attempts, j.max_attempts,
                          j.last_processed_product_id, j.total_processed, j.lease_owner,
                          j.lease_expires_at, j.next_retry_at, j.last_error,
                          j.created_at, j.updated_at, j.completed_at
                """;

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("workerInstanceId", workerInstanceId)
                .addValue("leaseSeconds", leaseSeconds);

        List<SearchSyncJobRow> claimed = namedJdbcTemplate.query(sql, params, (rs, rowNum) -> mapRow(rs));
        return claimed.stream().findFirst();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BatchResult processBatchAndFence(
            SearchSyncJobRow job,
            String workerInstanceId,
            int batchSize,
            int leaseSeconds
    ) {
        namedJdbcTemplate.getJdbcTemplate().execute("SELECT set_config('retailhigh.defer_search_sync', 'on', true)");
        namedJdbcTemplate.getJdbcTemplate().execute("SELECT set_config('lock_timeout', '1500ms', true)");
        namedJdbcTemplate.getJdbcTemplate().execute("SELECT set_config('statement_timeout', '10000ms', true)");

        String entityFilterCol = "BRAND".equals(job.entityType()) ? "p.brand_id" : "p.category_id";
        String batchUpdateSql = """
                WITH target AS (
                    SELECT p.id
                    FROM products p
                    WHERE\s""" + entityFilterCol + """
                 = :entityId
                      AND p.id > COALESCE(CAST(:lastProcessedProductId AS UUID), '00000000-0000-0000-0000-000000000000'::uuid)
                    ORDER BY p.id ASC
                    LIMIT :batchSize
                )
                UPDATE products p
                SET
                    search_vector =
                        setweight(to_tsvector('simple', coalesce(p.name, '')), 'A') ||
                        setweight(to_tsvector('simple', coalesce(b.name, '') || ' ' || coalesce(c.name, '')), 'B') ||
                        setweight(to_tsvector('simple', coalesce(p.unit_label, '') || ' ' || coalesce(p.description, '')), 'C'),
                    updated_at = clock_timestamp()
                FROM target t, brands b, categories c
                WHERE p.id = t.id
                  AND b.id = p.brand_id
                  AND c.id = p.category_id
                RETURNING p.id
                """;

        MapSqlParameterSource batchParams = new MapSqlParameterSource()
                .addValue("entityId", job.entityId())
                .addValue("lastProcessedProductId", job.lastProcessedProductId(), Types.OTHER)
                .addValue("batchSize", batchSize);

        List<UUID> updatedIds = namedJdbcTemplate.query(
                batchUpdateSql,
                batchParams,
                (rs, rowNum) -> rs.getObject("id", UUID.class)
        );

        int batchCount = updatedIds.size();
        UUID batchMaxProductId = job.lastProcessedProductId();
        for (UUID updatedId : updatedIds) {
            if (batchMaxProductId == null || compareUnsignedUuid(updatedId, batchMaxProductId) > 0) {
                batchMaxProductId = updatedId;
            }
        }

        if (batchCount > 0) {
            String checkpointSql = """
                    UPDATE search_sync_jobs
                    SET
                        last_processed_product_id = :batchMaxProductId,
                        total_processed           = total_processed + :batchCount,
                        lease_expires_at          = clock_timestamp() + make_interval(secs => :leaseSeconds),
                        updated_at                = clock_timestamp()
                    WHERE id = :jobId
                      AND status = 'running'
                      AND lease_owner = :workerInstanceId
                      AND lease_expires_at > clock_timestamp()
                    """;
            int checkpointRows = namedJdbcTemplate.update(
                    checkpointSql,
                    new MapSqlParameterSource()
                            .addValue("batchMaxProductId", batchMaxProductId)
                            .addValue("batchCount", batchCount)
                            .addValue("leaseSeconds", leaseSeconds)
                            .addValue("jobId", job.id())
                            .addValue("workerInstanceId", workerInstanceId)
            );
            if (checkpointRows == 0) {
                throw new LeaseLostException(
                        job.id(),
                        workerInstanceId,
                        "Lost lease during batch checkpoint for job " + job.id()
                );
            }
        }

        boolean completed = batchCount < batchSize;
        if (completed) {
            String completeSql = """
                    UPDATE search_sync_jobs
                    SET
                        status           = 'completed',
                        completed_at     = clock_timestamp(),
                        lease_owner      = NULL,
                        lease_expires_at = NULL,
                        updated_at       = clock_timestamp()
                    WHERE id = :jobId
                      AND status = 'running'
                      AND lease_owner = :workerInstanceId
                      AND lease_expires_at > clock_timestamp()
                    """;
            int completeRows = namedJdbcTemplate.update(
                    completeSql,
                    new MapSqlParameterSource()
                            .addValue("jobId", job.id())
                            .addValue("workerInstanceId", workerInstanceId)
            );
            if (completeRows == 0) {
                throw new LeaseLostException(
                        job.id(),
                        workerInstanceId,
                        "Lost lease during job completion for job " + job.id()
                );
            }
        }

        return new BatchResult(completed, batchMaxProductId, batchCount);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void renewHeartbeat(UUID jobId, String workerInstanceId, int leaseSeconds) {
        String sql = """
                UPDATE search_sync_jobs
                SET
                    lease_expires_at = clock_timestamp() + make_interval(secs => :leaseSeconds),
                    updated_at       = clock_timestamp()
                WHERE id = :jobId
                  AND status = 'running'
                  AND lease_owner = :workerInstanceId
                  AND lease_expires_at > clock_timestamp()
                """;
        int updated = namedJdbcTemplate.update(
                sql,
                new MapSqlParameterSource()
                        .addValue("leaseSeconds", leaseSeconds)
                        .addValue("jobId", jobId)
                        .addValue("workerInstanceId", workerInstanceId)
        );
        if (updated == 0) {
            throw new LeaseLostException(jobId, workerInstanceId, "Lost lease during heartbeat renewal for job " + jobId);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void releaseAfterFailure(
            UUID jobId,
            String entityType,
            UUID entityId,
            String workerInstanceId,
            int attempts,
            int maxAttempts,
            String errorMessage
    ) {
        List<UUID> owned = namedJdbcTemplate.query(
                """
                SELECT id
                FROM search_sync_jobs
                WHERE id = :jobId
                  AND status = 'running'
                  AND lease_owner = :workerInstanceId
                FOR UPDATE
                """,
                new MapSqlParameterSource()
                        .addValue("jobId", jobId)
                        .addValue("workerInstanceId", workerInstanceId),
                (rs, rowNum) -> rs.getObject("id", UUID.class)
        );
        if (owned.isEmpty()) {
            return;
        }

        String truncatedError = errorMessage != null && errorMessage.length() > 2000
                ? errorMessage.substring(0, 2000)
                : errorMessage;

        if (attempts >= maxAttempts) {
            String failSql = """
                    UPDATE search_sync_jobs
                    SET
                        status           = 'failed',
                        lease_owner      = NULL,
                        lease_expires_at = NULL,
                        last_error       = :lastError,
                        updated_at       = clock_timestamp()
                    WHERE id = :jobId
                      AND status = 'running'
                      AND lease_owner = :workerInstanceId
                    """;
            namedJdbcTemplate.update(
                    failSql,
                    new MapSqlParameterSource()
                            .addValue("lastError", truncatedError)
                            .addValue("jobId", jobId)
                            .addValue("workerInstanceId", workerInstanceId)
            );
            return;
        }

        // If another rename coalesced into a pending row while this job was running, fold it before returning to pending
        int deletedCoalesced = namedJdbcTemplate.update(
                """
                DELETE FROM search_sync_jobs
                WHERE entity_type = :entityType
                  AND entity_id = :entityId
                  AND status = 'pending'
                  AND id <> :jobId
                """,
                new MapSqlParameterSource()
                        .addValue("entityType", entityType)
                        .addValue("entityId", entityId)
                        .addValue("jobId", jobId)
        );

        int backoffSeconds = Math.min(900, 30 * (1 << Math.min(Math.max(attempts - 1, 0), 10)));
        String retrySql = """
                UPDATE search_sync_jobs
                SET
                    status                    = 'pending',
                    lease_owner               = NULL,
                    lease_expires_at          = NULL,
                    next_retry_at             = clock_timestamp() + make_interval(secs => :backoffSeconds),
                    last_error                = :lastError,
                    last_processed_product_id = CASE WHEN :resetCursor THEN NULL ELSE last_processed_product_id END,
                    updated_at                = clock_timestamp()
                WHERE id = :jobId
                  AND status = 'running'
                  AND lease_owner = :workerInstanceId
                """;
        namedJdbcTemplate.update(
                retrySql,
                new MapSqlParameterSource()
                        .addValue("backoffSeconds", backoffSeconds)
                        .addValue("lastError", truncatedError)
                        .addValue("resetCursor", deletedCoalesced > 0)
                        .addValue("jobId", jobId)
                        .addValue("workerInstanceId", workerInstanceId)
        );
    }

    @Transactional(readOnly = true)
    public PagedResponse<SearchSyncJobResponse> listJobs(
            String rawStatus,
            String rawEntityType,
            String rawSort,
            String rawDir,
            int rawLimit,
            String cursorToken
    ) {
        namedJdbcTemplate.getJdbcTemplate().execute("SELECT set_config('statement_timeout', '2000ms', true)");

        int limit = validateLimit(rawLimit);
        String status = normalizeOptionalStatus(rawStatus);
        String entityType = normalizeOptionalEntityType(rawEntityType);
        SyncJobSort sort = SyncJobSort.fromWire(rawSort);
        String dir = normalizeDirection(rawDir, sort);
        String qh = computeQueryHash(status, entityType, sort, dir);

        DecodedCursor cursor = null;
        if (cursorToken != null && !cursorToken.isBlank()) {
            cursor = cursorCodec.decodeAndVerify(
                    cursorToken,
                    CursorCodec.EP_ADMIN_SYNC_JOBS,
                    sort.wireName(),
                    dir,
                    qh,
                    null,
                    null
            );
        }

        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("limitPlusOne", limit + 1);

        StringBuilder sql = new StringBuilder("""
                SELECT j.id, j.entity_type, j.entity_id, j.status, j.attempts, j.max_attempts,
                       j.last_processed_product_id, j.total_processed, j.lease_owner,
                       j.lease_expires_at, j.next_retry_at, j.last_error,
                       j.created_at, j.updated_at, j.completed_at
                FROM search_sync_jobs j
                WHERE 1 = 1
                """);

        if (status != null) {
            params.addValue("status", status);
            sql.append("  AND j.status = :status\n");
        }
        if (entityType != null) {
            params.addValue("entityType", entityType);
            sql.append("  AND j.entity_type = :entityType\n");
        }

        if (cursor != null) {
            CursorCodec.assertKeyArity(cursor.k(), 2);
            long kMicros = CursorCodec.readLong(cursor.k().get(0));
            UUID kId = CursorCodec.readUuid(cursor.k().get(1));
            OffsetDateTime kCreatedAt = OffsetDateTime.ofInstant(CursorCodec.fromEpochMicros(kMicros), ZoneOffset.UTC);
            params.addValue("kCreatedAt", kCreatedAt, Types.TIMESTAMP_WITH_TIMEZONE);
            params.addValue("kId", kId);
            String cmp = "asc".equals(dir) ? ">" : "<";
            sql.append("  AND (j.created_at ").append(cmp).append(" :kCreatedAt OR (j.created_at = :kCreatedAt AND j.id ")
                    .append(cmp).append(" :kId))\n");
        }

        String sqlDir = "asc".equals(dir) ? "ASC" : "DESC";
        sql.append("ORDER BY j.created_at ").append(sqlDir).append(", j.id ").append(sqlDir).append('\n');
        sql.append("LIMIT :limitPlusOne");

        List<SearchSyncJobRow> rows = namedJdbcTemplate.query(sql.toString(), params, (rs, rowNum) -> mapRow(rs));
        boolean hasNext = rows.size() > limit;
        List<SearchSyncJobRow> pageRows = hasNext ? rows.subList(0, limit) : rows;
        List<SearchSyncJobResponse> items = pageRows.stream().map(SearchSyncJobJdbcRepository::toResponse).toList();

        String nextCursor = null;
        if (hasNext && !pageRows.isEmpty()) {
            SearchSyncJobRow last = pageRows.getLast();
            nextCursor = cursorCodec.encode(new CursorPayload(
                    CursorCodec.EP_ADMIN_SYNC_JOBS,
                    sort.wireName(),
                    dir,
                    null,
                    null,
                    qh,
                    List.of(CursorCodec.toEpochMicros(last.createdAt()), last.id())
            ));
        }

        return new PagedResponse<>(items, nextCursor, hasNext);
    }

    private static int compareUnsignedUuid(UUID a, UUID b) {
        int msbCmp = Long.compareUnsigned(a.getMostSignificantBits(), b.getMostSignificantBits());
        if (msbCmp != 0) {
            return msbCmp;
        }
        return Long.compareUnsigned(a.getLeastSignificantBits(), b.getLeastSignificantBits());
    }

    private static String computeQueryHash(String status, String entityType, SyncJobSort sort, String dir) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("ep", CursorCodec.EP_ADMIN_SYNC_JOBS);
        params.put("status", status);
        params.put("entity_type", entityType);
        params.put("sort", sort.wireName());
        params.put("dir", dir);
        return CursorCodec.canonicalHash(params);
    }

    private static String normalizeOptionalStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (!VALID_STATUSES.contains(normalized)) {
            throw new BadRequestException("VALIDATION_ERROR", "Invalid status filter: " + raw);
        }
        return normalized;
    }

    private static String normalizeOptionalEntityType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_ENTITY_TYPES.contains(normalized)) {
            throw new BadRequestException("VALIDATION_ERROR", "Invalid entity_type filter: " + raw);
        }
        return normalized;
    }

    private static String normalizeDirection(String rawDir, SyncJobSort sort) {
        if (rawDir == null || rawDir.isBlank()) {
            return sort.defaultDir();
        }
        String normalized = rawDir.trim().toLowerCase(Locale.ROOT);
        if (!"asc".equals(normalized) && !"desc".equals(normalized)) {
            throw new BadRequestException("VALIDATION_ERROR", "Invalid sort direction: " + rawDir);
        }
        if (!sort.defaultDir().equals(normalized)) {
            throw new BadRequestException("VALIDATION_ERROR", sort.wireName() + " sort only supports dir=" + sort.defaultDir());
        }
        return normalized;
    }

    private static int validateLimit(int rawLimit) {
        if (rawLimit == 0) {
            return DEFAULT_LIMIT;
        }
        if (rawLimit < 1 || rawLimit > MAX_LIMIT) {
            throw new BadRequestException("VALIDATION_ERROR", "limit must be between 1 and 100");
        }
        return rawLimit;
    }

    private static SearchSyncJobRow mapRow(ResultSet rs) throws SQLException {
        return new SearchSyncJobRow(
                rs.getObject("id", UUID.class),
                rs.getString("entity_type"),
                rs.getObject("entity_id", UUID.class),
                rs.getString("status"),
                rs.getInt("attempts"),
                rs.getInt("max_attempts"),
                rs.getObject("last_processed_product_id", UUID.class),
                rs.getInt("total_processed"),
                rs.getString("lease_owner"),
                toInstantOrNull(rs.getObject("lease_expires_at", OffsetDateTime.class)),
                rs.getObject("next_retry_at", OffsetDateTime.class).toInstant(),
                rs.getString("last_error"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
                toInstantOrNull(rs.getObject("completed_at", OffsetDateTime.class))
        );
    }

    private static Instant toInstantOrNull(OffsetDateTime odt) {
        return odt != null ? odt.toInstant() : null;
    }

    private static SearchSyncJobResponse toResponse(SearchSyncJobRow row) {
        return new SearchSyncJobResponse(
                row.id(),
                row.entityType(),
                row.entityId(),
                row.status(),
                row.attempts(),
                row.maxAttempts(),
                row.lastProcessedProductId(),
                row.totalProcessed(),
                row.leaseOwner(),
                row.leaseExpiresAt() != null ? TimeConfig.formatIst(row.leaseExpiresAt()) : null,
                TimeConfig.formatIst(row.nextRetryAt()),
                row.lastError(),
                TimeConfig.formatIst(row.createdAt()),
                TimeConfig.formatIst(row.updatedAt()),
                row.completedAt() != null ? TimeConfig.formatIst(row.completedAt()) : null
        );
    }

    public record SearchSyncJobRow(
            UUID id,
            String entityType,
            UUID entityId,
            String status,
            int attempts,
            int maxAttempts,
            UUID lastProcessedProductId,
            int totalProcessed,
            String leaseOwner,
            Instant leaseExpiresAt,
            Instant nextRetryAt,
            String lastError,
            Instant createdAt,
            Instant updatedAt,
            Instant completedAt
    ) {
        public SearchSyncJobRow withCursor(UUID newLastProcessedProductId) {
            return new SearchSyncJobRow(
                    id, entityType, entityId, status, attempts, maxAttempts,
                    newLastProcessedProductId, totalProcessed, leaseOwner,
                    leaseExpiresAt, nextRetryAt, lastError, createdAt, updatedAt, completedAt
            );
        }
    }

    public record BatchResult(
            boolean completed,
            UUID lastProcessedProductId,
            int processedCount
    ) {
    }

    public enum SyncJobSort {
        CREATED_AT_DESC("created_at_desc", "desc"),
        CREATED_AT_ASC("created_at_asc", "asc");

        private final String wireName;
        private final String defaultDir;

        SyncJobSort(String wireName, String defaultDir) {
            this.wireName = wireName;
            this.defaultDir = defaultDir;
        }

        public String wireName() {
            return wireName;
        }

        public String defaultDir() {
            return defaultDir;
        }

        public static SyncJobSort fromWire(String raw) {
            if (raw == null || raw.isBlank()) {
                return CREATED_AT_DESC;
            }
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (SyncJobSort value : values()) {
                if (value.wireName.equals(normalized)) {
                    return value;
                }
            }
            throw new BadRequestException("VALIDATION_ERROR", "Invalid sort parameter: " + raw);
        }
    }
}
