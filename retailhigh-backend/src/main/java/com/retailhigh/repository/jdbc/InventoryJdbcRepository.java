package com.retailhigh.repository.jdbc;

import com.retailhigh.common.CursorCodec;
import com.retailhigh.common.CursorCodec.CursorPayload;
import com.retailhigh.common.CursorCodec.DecodedCursor;
import com.retailhigh.common.UuidV7Generator;
import com.retailhigh.config.TimeConfig;
import com.retailhigh.dto.InventoryDtos.InventoryResponse;
import com.retailhigh.dto.PagedResponse;
import com.retailhigh.exception.BadRequestException;
import com.retailhigh.exception.ConflictException;
import com.retailhigh.exception.NotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class InventoryJdbcRepository {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private final NamedParameterJdbcTemplate namedJdbcTemplate;
    private final CursorCodec cursorCodec;

    public InventoryJdbcRepository(NamedParameterJdbcTemplate namedJdbcTemplate, CursorCodec cursorCodec) {
        this.namedJdbcTemplate = namedJdbcTemplate;
        this.cursorCodec = cursorCodec;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InventoryResponse createInventory(
            UUID storeId,
            UUID productId,
            int quantityOnHand,
            int reservedQuantity,
            int reorderThreshold,
            LocalDate expiryDate,
            String aisleLocation
    ) {
        namedJdbcTemplate.getJdbcTemplate().execute(
                "SELECT set_config('lock_timeout', '1500ms', true), "
                        + "set_config('statement_timeout', '3000ms', true)"
        );

        String insertSql = """
                INSERT INTO inventory (
                    id, store_id, product_id, quantity_on_hand, reserved_quantity,
                    reorder_threshold, expiry_date, aisle_location, version, created_at, updated_at
                )
                VALUES (
                    :id, :storeId, :productId, :quantityOnHand, :reservedQuantity,
                    :reorderThreshold, CAST(:expiryDate AS DATE), CAST(:aisleLocation AS VARCHAR),
                    0, now(), now()
                )
                ON CONFLICT (store_id, product_id) DO NOTHING
                RETURNING id, store_id, product_id, quantity_on_hand, reserved_quantity,
                          available_quantity, reorder_threshold, expiry_date, aisle_location,
                          version, created_at, updated_at
                """;

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", UuidV7Generator.generate())
                .addValue("storeId", storeId)
                .addValue("productId", productId)
                .addValue("quantityOnHand", quantityOnHand)
                .addValue("reservedQuantity", reservedQuantity)
                .addValue("reorderThreshold", reorderThreshold)
                .addValue("expiryDate", expiryDate, Types.DATE)
                .addValue("aisleLocation", aisleLocation, Types.VARCHAR);

        try {
            List<InventoryResponse> inserted = namedJdbcTemplate.query(insertSql, params, (rs, rowNum) -> mapRow(rs));
            if (inserted.isEmpty()) {
                throw new ConflictException(
                        "INVENTORY_ALREADY_EXISTS",
                        "Inventory record already exists for this store and product"
                );
            }
            return inserted.getFirst();
        } catch (DataIntegrityViolationException ex) {
            String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
            if (msg.contains("uq_inventory_store_product") || msg.contains("duplicate key")) {
                throw new ConflictException(
                        "INVENTORY_ALREADY_EXISTS",
                        "Inventory record already exists for this store and product"
                );
            }
            if (msg.contains("inventory_product_id_fkey")) {
                throw new NotFoundException("PRODUCT_NOT_FOUND", "Product not found");
            }
            if (msg.contains("inventory_store_id_fkey")) {
                throw new NotFoundException("STORE_NOT_FOUND", "Store not found");
            }
            throw new BadRequestException("VALIDATION_ERROR", "Inventory payload violates database constraints");
        }
    }

    @Transactional(readOnly = true)
    public Optional<InventoryResponse> findByIdScoped(UUID inventoryId, UUID scopedStoreId) {
        namedJdbcTemplate.getJdbcTemplate().execute("SELECT set_config('statement_timeout', '2000ms', true)");
        String sql = """
                SELECT id, store_id, product_id, quantity_on_hand, reserved_quantity,
                       available_quantity, reorder_threshold, expiry_date, aisle_location,
                       version, created_at, updated_at
                FROM inventory
                WHERE id = :inventoryId
                  AND (CAST(:scopedStoreId AS UUID) IS NULL OR store_id = CAST(:scopedStoreId AS UUID))
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("inventoryId", inventoryId)
                .addValue("scopedStoreId", scopedStoreId, Types.OTHER);
        List<InventoryResponse> rows = namedJdbcTemplate.query(sql, params, (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InventoryResponse atomicPatch(UUID inventoryId, UUID scopedStoreId, PatchCommand cmd) {
        namedJdbcTemplate.getJdbcTemplate().execute(
                "SELECT set_config('lock_timeout', '1500ms', true), "
                        + "set_config('statement_timeout', '3000ms', true)"
        );

        String updateSql = """
                UPDATE inventory
                SET
                    quantity_on_hand  = quantity_on_hand + COALESCE(CAST(:qtyDelta AS INTEGER), 0),
                    reserved_quantity = reserved_quantity + COALESCE(CAST(:reservedDelta AS INTEGER), 0),
                    reorder_threshold = CASE WHEN :hasReorder THEN CAST(:reorderThreshold AS INTEGER) ELSE reorder_threshold END,
                    expiry_date       = CASE WHEN :hasExpiry  THEN CAST(:expiryDate AS DATE)          ELSE expiry_date END,
                    aisle_location    = CASE WHEN :hasAisle   THEN CAST(:aisleLocation AS VARCHAR)    ELSE aisle_location END,
                    version           = version + 1,
                    updated_at        = now()
                WHERE id = :inventoryId
                  AND (CAST(:scopedStoreId AS UUID) IS NULL OR store_id = CAST(:scopedStoreId AS UUID))
                  AND (CAST(:expectedVersion AS BIGINT) IS NULL OR version = CAST(:expectedVersion AS BIGINT))
                  AND (quantity_on_hand::bigint + COALESCE(CAST(:qtyDelta AS BIGINT), 0)) BETWEEN 0 AND 2147483647
                  AND (reserved_quantity::bigint + COALESCE(CAST(:reservedDelta AS BIGINT), 0)) BETWEEN 0 AND 2147483647
                  AND (reserved_quantity::bigint + COALESCE(CAST(:reservedDelta AS BIGINT), 0))
                      <= (quantity_on_hand::bigint + COALESCE(CAST(:qtyDelta AS BIGINT), 0))
                RETURNING id, store_id, product_id, quantity_on_hand, reserved_quantity,
                          available_quantity, reorder_threshold, expiry_date, aisle_location,
                          version, created_at, updated_at
                """;

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("inventoryId", inventoryId)
                .addValue("scopedStoreId", scopedStoreId, Types.OTHER)
                .addValue("qtyDelta", cmd.qtyDelta(), Types.INTEGER)
                .addValue("reservedDelta", cmd.reservedDelta(), Types.INTEGER)
                .addValue("hasReorder", cmd.hasReorder())
                .addValue("reorderThreshold", cmd.reorderThreshold(), Types.INTEGER)
                .addValue("hasExpiry", cmd.hasExpiry())
                .addValue("expiryDate", cmd.expiryDate(), Types.DATE)
                .addValue("hasAisle", cmd.hasAisle())
                .addValue("aisleLocation", cmd.aisleLocation(), Types.VARCHAR)
                .addValue("expectedVersion", cmd.expectedVersion(), Types.BIGINT);

        List<InventoryResponse> updated = namedJdbcTemplate.query(updateSql, params, (rs, rowNum) -> mapRow(rs));
        if (!updated.isEmpty()) {
            return updated.getFirst();
        }

        // Disambiguate why UPDATE matched 0 rows
        String diagSql = """
                SELECT version, quantity_on_hand, reserved_quantity
                FROM inventory
                WHERE id = :inventoryId
                  AND (CAST(:scopedStoreId AS UUID) IS NULL OR store_id = CAST(:scopedStoreId AS UUID))
                """;
        List<DiagRow> diagRows = namedJdbcTemplate.query(
                diagSql,
                new MapSqlParameterSource()
                        .addValue("inventoryId", inventoryId)
                        .addValue("scopedStoreId", scopedStoreId, Types.OTHER),
                (rs, rowNum) -> new DiagRow(
                        rs.getLong("version"),
                        rs.getInt("quantity_on_hand"),
                        rs.getInt("reserved_quantity")
                )
        );

        if (diagRows.isEmpty()) {
            throw new NotFoundException("INVENTORY_NOT_FOUND", "Inventory item not found");
        }
        DiagRow current = diagRows.getFirst();
        if (cmd.expectedVersion() != null && current.version() != cmd.expectedVersion()) {
            throw new ConflictException(
                    "VERSION_CONFLICT",
                    "Inventory version mismatch: expected " + cmd.expectedVersion() + " but was " + current.version()
            );
        }
        long projectedQty = (long) current.quantityOnHand() + (cmd.qtyDelta() != null ? cmd.qtyDelta() : 0L);
        long projectedReserved = (long) current.reservedQuantity() + (cmd.reservedDelta() != null ? cmd.reservedDelta() : 0L);
        if (projectedQty > Integer.MAX_VALUE || projectedReserved > Integer.MAX_VALUE) {
            throw new BadRequestException("VALIDATION_ERROR", "Requested delta exceeds maximum allowed integer quantity");
        }
        throw new ConflictException("INSUFFICIENT_STOCK", "Requested inventory adjustment exceeds available stock or non-negative bounds");
    }

    @Transactional(readOnly = true)
    public PagedResponse<InventoryResponse> list(
            UUID effectiveStoreId,
            UUID productId,
            boolean lowStockOnly,
            String rawSort,
            String rawDir,
            int rawLimit,
            String cursorToken
    ) {
        namedJdbcTemplate.getJdbcTemplate().execute("SELECT set_config('statement_timeout', '2000ms', true)");

        int limit = validateLimit(rawLimit);
        InventorySort sort = InventorySort.fromWire(rawSort);
        String dir = normalizeDirection(rawDir, sort);
        String qh = computeQueryHash(effectiveStoreId, productId, lowStockOnly, sort, dir);

        DecodedCursor cursor = null;
        if (cursorToken != null && !cursorToken.isBlank()) {
            cursor = cursorCodec.decodeAndVerify(
                    cursorToken,
                    CursorCodec.EP_INVENTORY_LIST,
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
                SELECT id, store_id, product_id, quantity_on_hand, reserved_quantity,
                       available_quantity, reorder_threshold, expiry_date, aisle_location,
                       version, created_at, updated_at
                FROM inventory i
                WHERE 1 = 1
                """);

        if (effectiveStoreId != null) {
            params.addValue("effectiveStoreId", effectiveStoreId);
            sql.append("  AND i.store_id = :effectiveStoreId\n");
        }
        if (productId != null) {
            params.addValue("productId", productId);
            sql.append("  AND i.product_id = :productId\n");
        }
        if (lowStockOnly) {
            sql.append("  AND i.available_quantity <= i.reorder_threshold\n");
        }

        String keyset = buildKeysetPredicate(sort, dir, cursor, params);
        if (keyset != null) {
            sql.append("  AND ").append(keyset).append('\n');
        }
        sql.append(buildOrderBy(sort, dir)).append('\n');
        sql.append("LIMIT :limitPlusOne");

        List<InventoryResponse> rows = namedJdbcTemplate.query(sql.toString(), params, (rs, rowNum) -> mapRow(rs));
        boolean hasNext = rows.size() > limit;
        List<InventoryResponse> items = hasNext ? rows.subList(0, limit) : rows;

        String nextCursor = null;
        if (hasNext && !items.isEmpty()) {
            InventoryResponse last = items.getLast();
            nextCursor = cursorCodec.encode(new CursorPayload(
                    CursorCodec.EP_INVENTORY_LIST,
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

    private static String buildOrderBy(InventorySort sort, String dir) {
        String sqlDir = "asc".equals(dir) ? "ASC" : "DESC";
        return switch (sort) {
            case ID_ASC -> "ORDER BY i.id " + sqlDir;
            case EXPIRY_ASC -> "ORDER BY i.expiry_date ASC NULLS LAST, i.id ASC";
            case AVAILABLE_ASC -> "ORDER BY i.available_quantity " + sqlDir + ", i.id " + sqlDir;
        };
    }

    private static String buildKeysetPredicate(
            InventorySort sort,
            String dir,
            DecodedCursor cursor,
            MapSqlParameterSource params
    ) {
        if (cursor == null) {
            return null;
        }
        String cmp = "asc".equals(dir) ? ">" : "<";
        return switch (sort) {
            case ID_ASC -> {
                CursorCodec.assertKeyArity(cursor.k(), 1);
                UUID kId = CursorCodec.readUuid(cursor.k().get(0));
                params.addValue("kId", kId);
                yield "i.id " + cmp + " :kId";
            }
            case EXPIRY_ASC -> {
                CursorCodec.assertKeyArity(cursor.k(), 2);
                LocalDate kExpiry = CursorCodec.readNullableLocalDate(cursor.k().get(0));
                UUID kId = CursorCodec.readUuid(cursor.k().get(1));
                params.addValue("kId", kId);
                if (kExpiry != null) {
                    params.addValue("kExpiry", kExpiry, Types.DATE);
                    yield "((i.expiry_date > :kExpiry) OR (i.expiry_date = :kExpiry AND i.id > :kId) OR i.expiry_date IS NULL)";
                }
                yield "(i.expiry_date IS NULL AND i.id > :kId)";
            }
            case AVAILABLE_ASC -> {
                CursorCodec.assertKeyArity(cursor.k(), 2);
                int kAvail = CursorCodec.readInt(cursor.k().get(0));
                UUID kId = CursorCodec.readUuid(cursor.k().get(1));
                params.addValue("kAvail", kAvail);
                params.addValue("kId", kId);
                yield "(i.available_quantity " + cmp + " :kAvail OR (i.available_quantity = :kAvail AND i.id " + cmp + " :kId))";
            }
        };
    }

    private static List<Object> buildCursorKey(InventorySort sort, InventoryResponse last) {
        return switch (sort) {
            case ID_ASC -> List.of(last.id());
            case EXPIRY_ASC -> last.expiryDate() != null
                    ? List.of(last.expiryDate(), last.id())
                    : Arrays.asList(null, last.id());
            case AVAILABLE_ASC -> List.of(last.availableQuantity(), last.id());
        };
    }

    private static String computeQueryHash(
            UUID effectiveStoreId,
            UUID productId,
            boolean lowStockOnly,
            InventorySort sort,
            String dir
    ) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("ep", CursorCodec.EP_INVENTORY_LIST);
        params.put("effective_store_id", effectiveStoreId != null ? effectiveStoreId.toString() : null);
        params.put("product_id", productId != null ? productId.toString() : null);
        params.put("low_stock_only", Boolean.toString(lowStockOnly));
        params.put("sort", sort.wireName());
        params.put("dir", dir);
        return CursorCodec.canonicalHash(params);
    }

    private static String normalizeDirection(String rawDir, InventorySort sort) {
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

    private static InventoryResponse mapRow(ResultSet rs) throws SQLException {
        Instant createdAt = rs.getObject("created_at", OffsetDateTime.class).toInstant();
        Instant updatedAt = rs.getObject("updated_at", OffsetDateTime.class).toInstant();
        return new InventoryResponse(
                rs.getObject("id", UUID.class),
                rs.getObject("store_id", UUID.class),
                rs.getObject("product_id", UUID.class),
                rs.getInt("quantity_on_hand"),
                rs.getInt("reserved_quantity"),
                rs.getInt("available_quantity"),
                rs.getInt("reorder_threshold"),
                rs.getObject("expiry_date", LocalDate.class),
                rs.getString("aisle_location"),
                rs.getLong("version"),
                TimeConfig.formatIst(createdAt),
                TimeConfig.formatIst(updatedAt)
        );
    }

    public record PatchCommand(
            Integer qtyDelta,
            Integer reservedDelta,
            boolean hasReorder,
            Integer reorderThreshold,
            boolean hasExpiry,
            LocalDate expiryDate,
            boolean hasAisle,
            String aisleLocation,
            Long expectedVersion
    ) {
    }

    public enum InventorySort {
        ID_ASC("id_asc", "asc"),
        EXPIRY_ASC("expiry_asc", "asc"),
        AVAILABLE_ASC("available_asc", "asc");

        private final String wireName;
        private final String defaultDir;

        InventorySort(String wireName, String defaultDir) {
            this.wireName = wireName;
            this.defaultDir = defaultDir;
        }

        public String wireName() {
            return wireName;
        }

        public String defaultDir() {
            return defaultDir;
        }

        public static InventorySort fromWire(String raw) {
            if (raw == null || raw.isBlank()) {
                return ID_ASC;
            }
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (InventorySort value : values()) {
                if (value.wireName.equals(normalized)) {
                    return value;
                }
            }
            throw new BadRequestException("VALIDATION_ERROR", "Invalid sort parameter: " + raw);
        }
    }

    private record DiagRow(long version, int quantityOnHand, int reservedQuantity) {
    }
}
