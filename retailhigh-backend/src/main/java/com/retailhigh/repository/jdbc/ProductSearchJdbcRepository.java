package com.retailhigh.repository.jdbc;

import com.retailhigh.common.CursorCodec;
import com.retailhigh.common.CursorCodec.CursorPayload;
import com.retailhigh.common.CursorCodec.DecodedCursor;
import com.retailhigh.config.TimeConfig;
import com.retailhigh.dto.PagedResponse;
import com.retailhigh.dto.ProductDtos.ProductResponse;
import com.retailhigh.dto.ProductDtos.StoreAvailabilitySummary;
import com.retailhigh.entity.UserRole;
import com.retailhigh.exception.BadRequestException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ProductSearchJdbcRepository {

    public static final String MODE_AUTO = "auto";
    public static final String MODE_EXACT = "exact";
    public static final String MODE_FTS = "fts";
    public static final String MODE_FUZZY = "fuzzy";

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private final NamedParameterJdbcTemplate namedJdbcTemplate;
    private final CursorCodec cursorCodec;

    public ProductSearchJdbcRepository(NamedParameterJdbcTemplate namedJdbcTemplate, CursorCodec cursorCodec) {
        this.namedJdbcTemplate = namedJdbcTemplate;
        this.cursorCodec = cursorCodec;
    }

    @Transactional(readOnly = true)
    public Optional<ProductResponse> findProductById(
            UUID productId,
            UUID effectiveStoreId,
            UserRole callerRole,
            boolean includeInactive
    ) {
        boolean hasStoreJoin = effectiveStoreId != null;
        String invCols = hasStoreJoin
                ? ",\n                    i.store_id AS inv_store_id,\n                    COALESCE(i.available_quantity, 0) AS inv_available_quantity,\n                    i.expiry_date AS inv_expiry_date\n"
                : "\n";
        String invJoin = hasStoreJoin
                ? "                LEFT JOIN inventory i ON i.product_id = p.id AND i.store_id = :effectiveStoreId\n"
                : "";

        String sql = """
                SELECT
                    p.id,
                    p.sku,
                    p.barcode,
                    p.name,
                    p.description,
                    p.brand_id,
                    b.name AS brand_name,
                    p.category_id,
                    c.name AS category_name,
                    p.mrp_paise,
                    p.selling_price_paise,
                    p.gst_bps,
                    p.unit_label,
                    p.pack_size,
                    p.is_active,
                    p.created_at,
                    p.updated_at,
                    0::numeric(12,6) AS rank_score""" + invCols + """
                FROM products p
                JOIN brands b ON b.id = p.brand_id
                JOIN categories c ON c.id = p.category_id
                """ + invJoin + """
                WHERE p.id = :productId
                """ + (includeInactive ? "" : "  AND p.is_active = TRUE\n");

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("productId", productId);
        if (hasStoreJoin) {
            params.addValue("effectiveStoreId", effectiveStoreId);
        }

        List<SearchRow> rows = namedJdbcTemplate.query(sql, params, (rs, rowNum) -> mapRow(rs, hasStoreJoin, callerRole));
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(rows.getFirst().response());
    }

    @Transactional(readOnly = true)
    public PagedResponse<ProductResponse> search(
            UserRole callerRole,
            String rawQuery,
            String rawMode,
            boolean fuzzyFlag,
            UUID categoryId,
            UUID brandId,
            UUID effectiveStoreId,
            boolean inStockOnly,
            Integer minPricePaise,
            Integer maxPricePaise,
            String rawSort,
            String rawDir,
            int rawLimit,
            String cursorToken
    ) {
        int limit = validateLimit(rawLimit);
        validatePriceRange(minPricePaise, maxPricePaise);

        String requestedMode = normalizeMode(rawMode);
        ProductSort sort = ProductSort.fromWire(rawSort);
        String dir = normalizeDirection(rawDir, sort);

        if (effectiveStoreId == null && (inStockOnly || sort == ProductSort.EXPIRY_ASC)) {
            throw new BadRequestException(
                    "STORE_ID_REQUIRED",
                    "store_id is required when in_stock_only=true or sort=expiry_asc"
            );
        }

        String trimmedQuery = rawQuery == null ? "" : rawQuery.trim();
        boolean hasQuery = !trimmedQuery.isEmpty();

        if (cursorToken != null && !cursorToken.isBlank()) {
            DecodedCursor envelope = cursorCodec.decodeAndVerifyEnvelope(cursorToken, CursorCodec.EP_PRODUCTS_SEARCH);
            String resolvedMode = envelope.mode();
            if (!MODE_EXACT.equals(resolvedMode) && !MODE_FTS.equals(resolvedMode) && !MODE_FUZZY.equals(resolvedMode)) {
                throw new BadRequestException("INVALID_CURSOR", "Invalid cursor search mode");
            }
            String canonicalQ = canonicalizeQuery(trimmedQuery, resolvedMode);
            String expectedQh = computeQueryHash(
                    canonicalQ, resolvedMode, fuzzyFlag, categoryId, brandId,
                    effectiveStoreId, inStockOnly, minPricePaise, maxPricePaise, sort, dir
            );
            DecodedCursor verified = cursorCodec.decodeAndVerify(
                    cursorToken,
                    CursorCodec.EP_PRODUCTS_SEARCH,
                    sort.wireName(),
                    dir,
                    expectedQh,
                    requestedMode,
                    fuzzyFlag
            );
            return executeSearch(
                    callerRole, trimmedQuery, hasQuery, resolvedMode, fuzzyFlag,
                    categoryId, brandId, effectiveStoreId, inStockOnly,
                    minPricePaise, maxPricePaise, sort, dir, limit, verified, false
            );
        }

        if (!hasQuery && (MODE_EXACT.equals(requestedMode) || MODE_FUZZY.equals(requestedMode)
                || (MODE_AUTO.equals(requestedMode) && fuzzyFlag))) {
            throw new BadRequestException("VALIDATION_ERROR", "q is required when using exact or fuzzy search mode");
        }

        boolean timeoutAlreadySet = false;
        String resolvedMode;
        if (!hasQuery) {
            resolvedMode = MODE_FTS;
        } else if (MODE_EXACT.equals(requestedMode)) {
            resolvedMode = MODE_EXACT;
        } else if (MODE_FUZZY.equals(requestedMode) || (MODE_AUTO.equals(requestedMode) && fuzzyFlag)) {
            resolvedMode = MODE_FUZZY;
        } else if (MODE_FTS.equals(requestedMode)) {
            resolvedMode = MODE_FTS;
        } else {
            // MODE_AUTO with non-blank q and fuzzy=false
            configureReadTransaction(true, false);
            timeoutAlreadySet = true;
            String exactQ = canonicalizeQuery(trimmedQuery, MODE_EXACT);
            if (!containsWhitespace(exactQ) && existsActiveExactSkuOrBarcode(exactQ)) {
                resolvedMode = MODE_EXACT;
            } else {
                PagedResponse<ProductResponse> ftsResult = executeSearch(
                        callerRole, trimmedQuery, true, MODE_FTS, false,
                        categoryId, brandId, effectiveStoreId, inStockOnly,
                        minPricePaise, maxPricePaise, sort, dir, limit, null, true
                );
                if (!ftsResult.items().isEmpty()) {
                    return ftsResult;
                }
                resolvedMode = MODE_FUZZY;
            }
        }

        return executeSearch(
                callerRole, trimmedQuery, hasQuery, resolvedMode, fuzzyFlag,
                categoryId, brandId, effectiveStoreId, inStockOnly,
                minPricePaise, maxPricePaise, sort, dir, limit, null, timeoutAlreadySet
        );
    }

    private PagedResponse<ProductResponse> executeSearch(
            UserRole callerRole,
            String trimmedQuery,
            boolean hasQuery,
            String resolvedMode,
            boolean fuzzyFlag,
            UUID categoryId,
            UUID brandId,
            UUID effectiveStoreId,
            boolean inStockOnly,
            Integer minPricePaise,
            Integer maxPricePaise,
            ProductSort sort,
            String dir,
            int limit,
            DecodedCursor cursor,
            boolean timeoutAlreadySet
    ) {
        boolean needsTimeout = !timeoutAlreadySet;
        boolean needsTrigramThreshold = MODE_FUZZY.equals(resolvedMode) && hasQuery;
        configureReadTransaction(needsTimeout, needsTrigramThreshold);

        String canonicalQ = canonicalizeQuery(trimmedQuery, resolvedMode);
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("limitPlusOne", limit + 1);

        String scoreExpr;
        String textPredicate;
        if (!hasQuery) {
            scoreExpr = "0::numeric(12,6)";
            textPredicate = null;
        } else if (MODE_EXACT.equals(resolvedMode)) {
            scoreExpr = "1::numeric(12,6)";
            params.addValue("exactQ", canonicalQ);
            textPredicate = "(p.sku = :exactQ OR p.barcode = :exactQ)";
        } else if (MODE_FTS.equals(resolvedMode)) {
            params.addValue("ftsQ", canonicalQ);
            params.addValue("prefixLike", escapeLike(canonicalQ) + "%");
            scoreExpr = "ROUND((ts_rank_cd(p.search_vector, websearch_to_tsquery('simple', :ftsQ), 32) "
                    + "+ CASE WHEN p.name ILIKE :prefixLike ESCAPE '\\' THEN 0.5 ELSE 0.0 END)::numeric, 6)";
            textPredicate = "p.search_vector @@ websearch_to_tsquery('simple', :ftsQ)";
        } else {
            params.addValue("fuzzyQ", canonicalQ);
            scoreExpr = "ROUND(word_similarity(:fuzzyQ, p.name)::numeric, 6)";
            textPredicate = ":fuzzyQ <% p.name";
        }

        StringBuilder baseWhere = new StringBuilder("WHERE p.is_active = TRUE\n");
        if (textPredicate != null) {
            baseWhere.append("  AND ").append(textPredicate).append('\n');
        }
        if (categoryId != null) {
            params.addValue("categoryId", categoryId);
            baseWhere.append("  AND p.category_id = :categoryId\n");
        }
        if (brandId != null) {
            params.addValue("brandId", brandId);
            baseWhere.append("  AND p.brand_id = :brandId\n");
        }
        if (minPricePaise != null) {
            params.addValue("minPrice", minPricePaise);
            baseWhere.append("  AND p.selling_price_paise >= :minPrice\n");
        }
        if (maxPricePaise != null) {
            params.addValue("maxPrice", maxPricePaise);
            baseWhere.append("  AND p.selling_price_paise <= :maxPrice\n");
        }

        boolean hasStoreJoin = effectiveStoreId != null;
        String invSelectCols = hasStoreJoin
                ? ",\n                    i.store_id AS inv_store_id,\n                    COALESCE(i.available_quantity, 0) AS inv_available_quantity,\n                    i.expiry_date AS inv_expiry_date\n"
                : "\n";
        String invJoinSql = "";
        if (hasStoreJoin) {
            params.addValue("effectiveStoreId", effectiveStoreId);
            if (inStockOnly) {
                invJoinSql = "                INNER JOIN inventory i ON i.product_id = p.id AND i.store_id = :effectiveStoreId AND i.available_quantity > 0\n";
            } else {
                invJoinSql = "                LEFT JOIN inventory i ON i.product_id = p.id AND i.store_id = :effectiveStoreId\n";
            }
        }

        String innerSql = """
                SELECT
                    p.id,
                    p.sku,
                    p.barcode,
                    p.name,
                    p.description,
                    p.brand_id,
                    b.name AS brand_name,
                    p.category_id,
                    c.name AS category_name,
                    p.mrp_paise,
                    p.selling_price_paise,
                    p.gst_bps,
                    p.unit_label,
                    p.pack_size,
                    p.is_active,
                    p.created_at,
                    p.updated_at,
                """ + "    " + scoreExpr + " AS rank_score" + invSelectCols + """
                FROM products p
                JOIN brands b ON b.id = p.brand_id
                JOIN categories c ON c.id = p.category_id
                """ + invJoinSql + baseWhere;

        String finalSql;
        String keysetCondition = buildKeysetPredicate(sort, dir, cursor, params);
        String orderByClause = buildOrderBy(sort, dir);

        if (sort == ProductSort.RELEVANCE) {
            StringBuilder outer = new StringBuilder("SELECT * FROM (\n").append(innerSql).append(") sub\n");
            if (keysetCondition != null) {
                outer.append("WHERE ").append(keysetCondition.replace("p.", "sub.")).append('\n');
            }
            outer.append(orderByClause.replace("p.", "sub.")).append('\n');
            outer.append("LIMIT :limitPlusOne");
            finalSql = outer.toString();
        } else {
            StringBuilder direct = new StringBuilder(innerSql);
            if (keysetCondition != null) {
                direct.append("  AND ").append(keysetCondition).append('\n');
            }
            direct.append(orderByClause).append('\n');
            direct.append("LIMIT :limitPlusOne");
            finalSql = direct.toString();
        }

        List<SearchRow> rows = namedJdbcTemplate.query(finalSql, params, (rs, rowNum) -> mapRow(rs, hasStoreJoin, callerRole));
        boolean hasNext = rows.size() > limit;
        List<SearchRow> pageRows = hasNext ? rows.subList(0, limit) : rows;
        List<ProductResponse> items = pageRows.stream().map(SearchRow::response).toList();

        String nextCursor = null;
        if (hasNext && !pageRows.isEmpty()) {
            SearchRow last = pageRows.getLast();
            String qh = computeQueryHash(
                    canonicalQ, resolvedMode, fuzzyFlag, categoryId, brandId,
                    effectiveStoreId, inStockOnly, minPricePaise, maxPricePaise, sort, dir
            );
            nextCursor = cursorCodec.encode(new CursorPayload(
                    CursorCodec.EP_PRODUCTS_SEARCH,
                    sort.wireName(),
                    dir,
                    resolvedMode,
                    fuzzyFlag,
                    qh,
                    buildCursorKey(sort, last)
            ));
        }
        return new PagedResponse<>(items, nextCursor, hasNext);
    }

    private boolean existsActiveExactSkuOrBarcode(String exactQ) {
        String sql = "SELECT EXISTS (SELECT 1 FROM products p WHERE p.is_active = TRUE AND (p.sku = :exactQ OR p.barcode = :exactQ))";
        Boolean exists = namedJdbcTemplate.queryForObject(sql, new MapSqlParameterSource("exactQ", exactQ), Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    private void configureReadTransaction(boolean setTimeout, boolean setTrigramThreshold) {
        if (setTimeout && setTrigramThreshold) {
            namedJdbcTemplate.getJdbcTemplate().execute(
                    "SELECT set_config('statement_timeout', '2000ms', true), "
                            + "set_config('pg_trgm.word_similarity_threshold', '0.35', true)"
            );
        } else if (setTimeout) {
            namedJdbcTemplate.getJdbcTemplate().execute(
                    "SELECT set_config('statement_timeout', '2000ms', true)"
            );
        } else if (setTrigramThreshold) {
            namedJdbcTemplate.getJdbcTemplate().execute(
                    "SELECT set_config('pg_trgm.word_similarity_threshold', '0.35', true)"
            );
        }
    }

    private static String buildOrderBy(ProductSort sort, String dir) {
        String sqlDir = "asc".equals(dir) ? "ASC" : "DESC";
        return switch (sort) {
            case RELEVANCE -> "ORDER BY rank_score " + sqlDir + ", id " + sqlDir;
            case PRICE_ASC, PRICE_DESC -> "ORDER BY p.selling_price_paise " + sqlDir + ", p.id " + sqlDir;
            case NEWEST -> "ORDER BY p.created_at " + sqlDir + ", p.id " + sqlDir;
            case NAME_ASC -> "ORDER BY p.name " + sqlDir + ", p.id " + sqlDir;
            case EXPIRY_ASC -> "ORDER BY i.expiry_date ASC NULLS LAST, p.id ASC";
        };
    }

    private static String buildKeysetPredicate(
            ProductSort sort,
            String dir,
            DecodedCursor cursor,
            MapSqlParameterSource params
    ) {
        if (cursor == null) {
            return null;
        }
        CursorCodec.assertKeyArity(cursor.k(), 2);
        String cmp = "asc".equals(dir) ? ">" : "<";
        return switch (sort) {
            case RELEVANCE -> {
                BigDecimal kScore = CursorCodec.readBigDecimal(cursor.k().get(0));
                UUID kId = CursorCodec.readUuid(cursor.k().get(1));
                params.addValue("kScore", kScore, Types.NUMERIC);
                params.addValue("kId", kId);
                yield "(rank_score " + cmp + " :kScore OR (rank_score = :kScore AND id " + cmp + " :kId))";
            }
            case PRICE_ASC, PRICE_DESC -> {
                int kPrice = CursorCodec.readInt(cursor.k().get(0));
                UUID kId = CursorCodec.readUuid(cursor.k().get(1));
                params.addValue("kPrice", kPrice);
                params.addValue("kId", kId);
                yield "(p.selling_price_paise " + cmp + " :kPrice OR (p.selling_price_paise = :kPrice AND p.id " + cmp + " :kId))";
            }
            case NEWEST -> {
                long kMicros = CursorCodec.readLong(cursor.k().get(0));
                UUID kId = CursorCodec.readUuid(cursor.k().get(1));
                OffsetDateTime kCreated = OffsetDateTime.ofInstant(CursorCodec.fromEpochMicros(kMicros), ZoneOffset.UTC);
                params.addValue("kCreatedAt", kCreated, Types.TIMESTAMP_WITH_TIMEZONE);
                params.addValue("kId", kId);
                yield "(p.created_at " + cmp + " :kCreatedAt OR (p.created_at = :kCreatedAt AND p.id " + cmp + " :kId))";
            }
            case NAME_ASC -> {
                String kName = CursorCodec.readNonNullString(cursor.k().get(0));
                UUID kId = CursorCodec.readUuid(cursor.k().get(1));
                params.addValue("kName", kName);
                params.addValue("kId", kId);
                yield "(p.name " + cmp + " :kName OR (p.name = :kName AND p.id " + cmp + " :kId))";
            }
            case EXPIRY_ASC -> {
                LocalDate kExpiry = CursorCodec.readNullableLocalDate(cursor.k().get(0));
                UUID kId = CursorCodec.readUuid(cursor.k().get(1));
                params.addValue("kId", kId);
                if (kExpiry != null) {
                    params.addValue("kExpiry", kExpiry, Types.DATE);
                    yield "((i.expiry_date > :kExpiry) OR (i.expiry_date = :kExpiry AND p.id > :kId) OR i.expiry_date IS NULL)";
                }
                yield "(i.expiry_date IS NULL AND p.id > :kId)";
            }
        };
    }

    private static List<Object> buildCursorKey(ProductSort sort, SearchRow row) {
        return switch (sort) {
            case RELEVANCE -> List.of(row.rankScore(), row.id());
            case PRICE_ASC, PRICE_DESC -> List.of(row.response().sellingPricePaise(), row.id());
            case NEWEST -> List.of(CursorCodec.toEpochMicros(row.createdAt()), row.id());
            case NAME_ASC -> List.of(row.response().name(), row.id());
            case EXPIRY_ASC -> row.expiryDate() != null
                    ? List.of(row.expiryDate(), row.id())
                    : java.util.Arrays.asList(null, row.id());
        };
    }

    private static String computeQueryHash(
            String canonicalQ,
            String resolvedMode,
            boolean fuzzyFlag,
            UUID categoryId,
            UUID brandId,
            UUID effectiveStoreId,
            boolean inStockOnly,
            Integer minPricePaise,
            Integer maxPricePaise,
            ProductSort sort,
            String dir
    ) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("ep", CursorCodec.EP_PRODUCTS_SEARCH);
        params.put("q_canonical", canonicalQ);
        params.put("mode", resolvedMode);
        params.put("fuzzy", Boolean.toString(fuzzyFlag));
        params.put("category_id", categoryId != null ? categoryId.toString() : null);
        params.put("brand_id", brandId != null ? brandId.toString() : null);
        params.put("effective_store_id", effectiveStoreId != null ? effectiveStoreId.toString() : null);
        params.put("in_stock_only", Boolean.toString(inStockOnly));
        params.put("min_price_paise", minPricePaise != null ? minPricePaise.toString() : null);
        params.put("max_price_paise", maxPricePaise != null ? maxPricePaise.toString() : null);
        params.put("sort", sort.wireName());
        params.put("dir", dir);
        return CursorCodec.canonicalHash(params);
    }

    public static String canonicalizeQuery(String trimmedQuery, String resolvedMode) {
        if (trimmedQuery == null || trimmedQuery.isEmpty()) {
            return "";
        }
        String nfc = Normalizer.normalize(trimmedQuery, Normalizer.Form.NFC);
        if (MODE_EXACT.equals(resolvedMode)) {
            return nfc;
        }
        return nfc.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String normalizeMode(String rawMode) {
        if (rawMode == null || rawMode.isBlank()) {
            return MODE_AUTO;
        }
        String normalized = rawMode.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case MODE_AUTO, MODE_EXACT, MODE_FTS, MODE_FUZZY -> normalized;
            default -> throw new BadRequestException("VALIDATION_ERROR", "Invalid search mode: " + rawMode);
        };
    }

    private static String normalizeDirection(String rawDir, ProductSort sort) {
        if (rawDir == null || rawDir.isBlank()) {
            return sort.defaultDir();
        }
        String normalized = rawDir.trim().toLowerCase(Locale.ROOT);
        if (!"asc".equals(normalized) && !"desc".equals(normalized)) {
            throw new BadRequestException("VALIDATION_ERROR", "Invalid sort direction: " + rawDir);
        }
        if (sort.fixedDirection() && !sort.defaultDir().equals(normalized)) {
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

    private static void validatePriceRange(Integer minPricePaise, Integer maxPricePaise) {
        if (minPricePaise != null && minPricePaise < 0) {
            throw new BadRequestException("VALIDATION_ERROR", "min_price_paise must be non-negative");
        }
        if (maxPricePaise != null && maxPricePaise < 0) {
            throw new BadRequestException("VALIDATION_ERROR", "max_price_paise must be non-negative");
        }
        if (minPricePaise != null && maxPricePaise != null && minPricePaise > maxPricePaise) {
            throw new BadRequestException("VALIDATION_ERROR", "min_price_paise must not exceed max_price_paise");
        }
    }

    private static boolean containsWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static String escapeLike(String input) {
        return input
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private static SearchRow mapRow(ResultSet rs, boolean hasInventoryJoin, UserRole callerRole) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        Instant createdAt = rs.getObject("created_at", OffsetDateTime.class).toInstant();
        Instant updatedAt = rs.getObject("updated_at", OffsetDateTime.class).toInstant();
        BigDecimal rankScore = rs.getBigDecimal("rank_score");
        LocalDate expiryDate = null;
        StoreAvailabilitySummary availability = null;

        if (hasInventoryJoin) {
            UUID invStoreId = rs.getObject("inv_store_id", UUID.class);
            if (invStoreId != null) {
                int availQty = rs.getInt("inv_available_quantity");
                LocalDate invExpiry = rs.getObject("inv_expiry_date", LocalDate.class);
                expiryDate = invExpiry;
                LocalDate visibleExpiry = callerRole == UserRole.CUSTOMER ? null : invExpiry;
                availability = new StoreAvailabilitySummary(invStoreId, availQty > 0, availQty, visibleExpiry);
            }
        }

        ProductResponse response = new ProductResponse(
                id,
                rs.getString("sku"),
                rs.getString("barcode"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getObject("brand_id", UUID.class),
                rs.getString("brand_name"),
                rs.getObject("category_id", UUID.class),
                rs.getString("category_name"),
                rs.getInt("mrp_paise"),
                rs.getInt("selling_price_paise"),
                rs.getInt("gst_bps"),
                rs.getString("unit_label"),
                rs.getBigDecimal("pack_size"),
                rs.getBoolean("is_active"),
                availability,
                TimeConfig.formatIst(createdAt),
                TimeConfig.formatIst(updatedAt)
        );
        return new SearchRow(id, createdAt, rankScore, expiryDate, response);
    }

    public enum ProductSort {
        RELEVANCE("relevance", "desc", false),
        PRICE_ASC("price_asc", "asc", true),
        PRICE_DESC("price_desc", "desc", true),
        NEWEST("newest", "desc", false),
        NAME_ASC("name_asc", "asc", true),
        EXPIRY_ASC("expiry_asc", "asc", true);

        private final String wireName;
        private final String defaultDir;
        private final boolean fixedDirection;

        ProductSort(String wireName, String defaultDir, boolean fixedDirection) {
            this.wireName = wireName;
            this.defaultDir = defaultDir;
            this.fixedDirection = fixedDirection;
        }

        public String wireName() {
            return wireName;
        }

        public String defaultDir() {
            return defaultDir;
        }

        public boolean fixedDirection() {
            return fixedDirection;
        }

        public static ProductSort fromWire(String raw) {
            if (raw == null || raw.isBlank()) {
                return RELEVANCE;
            }
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (ProductSort value : values()) {
                if (value.wireName.equals(normalized)) {
                    return value;
                }
            }
            throw new BadRequestException("VALIDATION_ERROR", "Invalid sort parameter: " + raw);
        }
    }

    private record SearchRow(
            UUID id,
            Instant createdAt,
            BigDecimal rankScore,
            LocalDate expiryDate,
            ProductResponse response
    ) {
    }
}
