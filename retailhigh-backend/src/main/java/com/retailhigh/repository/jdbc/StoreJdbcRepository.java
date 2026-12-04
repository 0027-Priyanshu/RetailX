package com.retailhigh.repository.jdbc;

import com.retailhigh.common.CursorCodec;
import com.retailhigh.common.CursorCodec.CursorPayload;
import com.retailhigh.common.CursorCodec.DecodedCursor;
import com.retailhigh.config.TimeConfig;
import com.retailhigh.dto.PagedResponse;
import com.retailhigh.dto.StoreDtos.StoreResponse;
import com.retailhigh.exception.BadRequestException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Repository
public class StoreJdbcRepository {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private final NamedParameterJdbcTemplate namedJdbcTemplate;
    private final CursorCodec cursorCodec;

    public StoreJdbcRepository(NamedParameterJdbcTemplate namedJdbcTemplate, CursorCodec cursorCodec) {
        this.namedJdbcTemplate = namedJdbcTemplate;
        this.cursorCodec = cursorCodec;
    }

    @Transactional(readOnly = true)
    public PagedResponse<StoreResponse> listStores(
            Boolean activeOnly,
            String rawCity,
            String rawQuery,
            String rawSort,
            String rawDir,
            int rawLimit,
            String cursorToken
    ) {
        namedJdbcTemplate.getJdbcTemplate().execute("SELECT set_config('statement_timeout', '2000ms', true)");

        int limit = validateLimit(rawLimit);
        StoreSort sort = StoreSort.fromWire(rawSort);
        String dir = normalizeDirection(rawDir, sort);
        String city = normalizeOptionalFilter(rawCity);
        String q = normalizeOptionalFilter(rawQuery);
        String qh = computeQueryHash(activeOnly, city, q, sort, dir);

        DecodedCursor cursor = null;
        if (cursorToken != null && !cursorToken.isBlank()) {
            cursor = cursorCodec.decodeAndVerify(
                    cursorToken,
                    CursorCodec.EP_STORES_LIST,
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
                SELECT id, code, name, phone, email::text AS email, address_line1, address_line2,
                       landmark, locality, city, district, state, pincode, timezone,
                       is_active, created_at, updated_at
                FROM stores s
                WHERE 1 = 1
                """);

        if (activeOnly != null) {
            params.addValue("activeOnly", activeOnly);
            sql.append("  AND s.is_active = :activeOnly\n");
        }
        if (city != null) {
            params.addValue("city", city);
            sql.append("  AND LOWER(s.city) = LOWER(:city)\n");
        }
        if (q != null) {
            params.addValue("qPattern", "%" + escapeLike(q) + "%");
            sql.append("  AND (s.name ILIKE :qPattern ESCAPE '\\' OR s.code ILIKE :qPattern ESCAPE '\\' "
                    + "OR s.city ILIKE :qPattern ESCAPE '\\' OR s.locality ILIKE :qPattern ESCAPE '\\')\n");
        }

        String keyset = buildKeysetPredicate(sort, dir, cursor, params);
        if (keyset != null) {
            sql.append("  AND ").append(keyset).append('\n');
        }
        sql.append(buildOrderBy(sort, dir)).append('\n');
        sql.append("LIMIT :limitPlusOne");

        List<StoreRow> rows = namedJdbcTemplate.query(sql.toString(), params, (rs, rowNum) -> mapRow(rs));
        boolean hasNext = rows.size() > limit;
        List<StoreRow> pageRows = hasNext ? rows.subList(0, limit) : rows;
        List<StoreResponse> items = pageRows.stream().map(StoreRow::response).toList();

        String nextCursor = null;
        if (hasNext && !pageRows.isEmpty()) {
            StoreRow last = pageRows.getLast();
            nextCursor = cursorCodec.encode(new CursorPayload(
                    CursorCodec.EP_STORES_LIST,
                    sort.wireName(),
                    dir,
                    null,
                    null,
                    qh,
                    buildCursorKey(sort, last)
            ));
        }

        return new PagedResponse<>(items, nextCursor, hasNext);
    }

    private static String buildOrderBy(StoreSort sort, String dir) {
        String sqlDir = "asc".equals(dir) ? "ASC" : "DESC";
        return switch (sort) {
            case NAME_ASC -> "ORDER BY s.name " + sqlDir + ", s.id " + sqlDir;
            case CREATED_AT_DESC -> "ORDER BY s.created_at " + sqlDir + ", s.id " + sqlDir;
            case ID_ASC -> "ORDER BY s.id " + sqlDir;
        };
    }

    private static String buildKeysetPredicate(
            StoreSort sort,
            String dir,
            DecodedCursor cursor,
            MapSqlParameterSource params
    ) {
        if (cursor == null) {
            return null;
        }
        String cmp = "asc".equals(dir) ? ">" : "<";
        return switch (sort) {
            case NAME_ASC -> {
                CursorCodec.assertKeyArity(cursor.k(), 2);
                String kName = CursorCodec.readNonNullString(cursor.k().get(0));
                UUID kId = CursorCodec.readUuid(cursor.k().get(1));
                params.addValue("kName", kName);
                params.addValue("kId", kId);
                yield "(s.name " + cmp + " :kName OR (s.name = :kName AND s.id " + cmp + " :kId))";
            }
            case CREATED_AT_DESC -> {
                CursorCodec.assertKeyArity(cursor.k(), 2);
                Instant kCreated = CursorCodec.fromEpochMicros(CursorCodec.readLong(cursor.k().get(0)));
                UUID kId = CursorCodec.readUuid(cursor.k().get(1));
                params.addValue("kCreated", Timestamp.from(kCreated));
                params.addValue("kId", kId);
                yield "(s.created_at " + cmp + " :kCreated OR (s.created_at = :kCreated AND s.id " + cmp + " :kId))";
            }
            case ID_ASC -> {
                CursorCodec.assertKeyArity(cursor.k(), 1);
                UUID kId = CursorCodec.readUuid(cursor.k().get(0));
                params.addValue("kId", kId);
                yield "s.id " + cmp + " :kId";
            }
        };
    }

    private static List<Object> buildCursorKey(StoreSort sort, StoreRow last) {
        return switch (sort) {
            case NAME_ASC -> List.of(last.response().name(), last.response().id());
            case CREATED_AT_DESC -> List.of(CursorCodec.toEpochMicros(last.createdAtInstant()), last.response().id());
            case ID_ASC -> List.of(last.response().id());
        };
    }

    private static String computeQueryHash(
            Boolean activeOnly,
            String city,
            String q,
            StoreSort sort,
            String dir
    ) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("ep", CursorCodec.EP_STORES_LIST);
        params.put("active_only", activeOnly != null ? activeOnly.toString() : null);
        params.put("city", city != null ? city.toLowerCase(Locale.ROOT) : null);
        params.put("q", q != null ? q.toLowerCase(Locale.ROOT) : null);
        params.put("sort", sort.wireName());
        params.put("dir", dir);
        return CursorCodec.canonicalHash(params);
    }

    private static String normalizeDirection(String rawDir, StoreSort sort) {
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

    private static String normalizeOptionalFilter(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String escapeLike(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private static StoreRow mapRow(ResultSet rs) throws SQLException {
        Instant createdAt = rs.getObject("created_at", OffsetDateTime.class).toInstant();
        Instant updatedAt = rs.getObject("updated_at", OffsetDateTime.class).toInstant();
        StoreResponse response = new StoreResponse(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("phone"),
                rs.getString("email"),
                rs.getString("address_line1"),
                rs.getString("address_line2"),
                rs.getString("landmark"),
                rs.getString("locality"),
                rs.getString("city"),
                rs.getString("district"),
                rs.getString("state"),
                rs.getString("pincode"),
                rs.getString("timezone"),
                rs.getBoolean("is_active"),
                TimeConfig.formatIst(createdAt),
                TimeConfig.formatIst(updatedAt)
        );
        return new StoreRow(response, createdAt);
    }

    private record StoreRow(StoreResponse response, Instant createdAtInstant) {
    }

    public enum StoreSort {
        NAME_ASC("name_asc", "asc"),
        CREATED_AT_DESC("created_at_desc", "desc"),
        ID_ASC("id_asc", "asc");

        private final String wireName;
        private final String defaultDir;

        StoreSort(String wireName, String defaultDir) {
            this.wireName = wireName;
            this.defaultDir = defaultDir;
        }

        public String wireName() {
            return wireName;
        }

        public String defaultDir() {
            return defaultDir;
        }

        public static StoreSort fromWire(String raw) {
            if (raw == null || raw.isBlank()) {
                return NAME_ASC;
            }
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (StoreSort value : values()) {
                if (value.wireName.equals(normalized)) {
                    return value;
                }
            }
            throw new BadRequestException("VALIDATION_ERROR", "Invalid sort parameter: " + raw);
        }
    }
}
