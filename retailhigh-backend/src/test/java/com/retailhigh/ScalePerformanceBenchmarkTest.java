package com.retailhigh;

import com.retailhigh.common.UuidV7Generator;
import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import com.retailhigh.repository.jdbc.InventoryJdbcRepository;
import com.retailhigh.repository.jdbc.ProductSearchJdbcRepository;
import com.retailhigh.repository.jdbc.SearchSyncJobJdbcRepository;
import com.retailhigh.repository.jpa.UserJpaRepository;
import com.retailhigh.security.PasswordHashingService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.io.StringReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("benchmark")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ScalePerformanceBenchmarkTest {

    private static final int STORE_COUNT = 15;
    private static final int CATEGORY_COUNT = 120;
    private static final int BRAND_COUNT = 500;
    private static final int PRODUCT_COUNT = 100_000;
    private static final int INVENTORY_COUNT = 350_000;
    // Prime stride coprime to STORE_COUNT=15 -> ~398 matching products (0.4% selectivity), present across all 15 stores
    private static final int TARGET_STRIDE = 251;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ProductSearchJdbcRepository productSearchRepository;

    @Autowired
    private InventoryJdbcRepository inventoryRepository;

    @Autowired
    private SearchSyncJobJdbcRepository syncJobRepository;

    @Autowired
    private UserJpaRepository userJpaRepository;

    @Autowired
    private PasswordHashingService passwordHashingService;

    @LocalServerPort
    private int port;

    @Autowired
    private RestTestClient restTestClient;

    @Autowired
    private JsonMapper jsonMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Test
    void benchmark100kProductsAnd350kInventoryRowsWithExplainAnalyzeAndConcurrency() throws Exception {
        List<UUID> storeIds = new ArrayList<>(STORE_COUNT);
        List<UUID> categoryIds = new ArrayList<>(CATEGORY_COUNT);
        List<UUID> brandIds = new ArrayList<>(BRAND_COUNT);
        List<UUID> productIds = new ArrayList<>(PRODUCT_COUNT);
        List<UUID> inventoryIds = new ArrayList<>(INVENTORY_COUNT);
        UUID benchUserId = null;

        try {
            long seedStartMs = System.currentTimeMillis();
            try (Connection conn = dataSource.getConnection()) {
                conn.setAutoCommit(false);
                CopyManager copy = conn.unwrap(PGConnection.class).getCopyAPI();

                // 1. 15 Stores
                StringBuilder storesCsv = new StringBuilder(4096);
                for (int i = 0; i < STORE_COUNT; i++) {
                    UUID id = UuidV7Generator.generate();
                    storeIds.add(id);
                    storesCsv.append(id).append(',')
                            .append("BENCH-ST-").append(String.format("%03d", i)).append(',')
                            .append("Retailhigh Benchmark Store ").append(i).append(',')
                            .append("+91980000").append(String.format("%04d", i)).append(',')
                            .append("Road ").append(i).append(',')
                            .append("Locality ").append(i).append(',')
                            .append("Bengaluru,Bengaluru Urban,Karnataka,5600").append(String.format("%02d", 10 + i)).append('\n');
                }
                copy.copyIn(
                        "COPY stores (id, code, name, phone, address_line1, locality, city, district, state, pincode) FROM STDIN (FORMAT CSV)",
                        new StringReader(storesCsv.toString())
                );

                // 2. 120 Categories
                String[] catBases = {"Flours & Grains", "Pulses & Dal", "Cooking Oils", "Dairy & Paneer", "Snacks & Namkeen", "Tea & Coffee", "Spices & Masalas", "Rice & Millets", "Biscuits & Bakery", "Personal Care"};
                StringBuilder catsCsv = new StringBuilder(8192);
                for (int i = 0; i < CATEGORY_COUNT; i++) {
                    UUID id = UuidV7Generator.generate();
                    categoryIds.add(id);
                    catsCsv.append(id).append(',')
                            .append(catBases[i % catBases.length]).append(" Tier ").append(i).append(',')
                            .append("bench-cat-").append(i).append('\n');
                }
                copy.copyIn(
                        "COPY categories (id, name, slug) FROM STDIN (FORMAT CSV)",
                        new StringReader(catsCsv.toString())
                );

                // 3. 500 Brands
                String[] brandBases = {"Aashirvaad", "Tata Sampann", "Fortune", "Amul", "Haldiram", "MTR", "Britannia", "Parle", "Dabur", "Patanjali"};
                StringBuilder brandsCsv = new StringBuilder(16384);
                for (int i = 0; i < BRAND_COUNT; i++) {
                    UUID id = UuidV7Generator.generate();
                    brandIds.add(id);
                    brandsCsv.append(id).append(',')
                            .append(brandBases[i % brandBases.length]).append(" Bench ").append(i).append(',')
                            .append("bench-brand-").append(i).append('\n');
                }
                copy.copyIn(
                        "COPY brands (id, name, slug) FROM STDIN (FORMAT CSV)",
                        new StringReader(brandsCsv.toString())
                );

                // 4. 100,000 Products with realistic supermarket cardinality (~0.4% selectivity for target search)
                try (Statement stmt = conn.createStatement()) {
                    stmt.execute("SELECT set_config('retailhigh.defer_search_sync', 'on', true)");
                }
                String[] adjectives = {
                        "Royal", "Classic", "Organic", "Heritage", "FarmFresh", "Pure", "Golden", "Premium",
                        "Daily", "Select", "Desi", "Village", "Natural", "Homestyle", "Shahi", "Swad",
                        "Kisan", "Harvest", "Green", "Fresh", "Choice", "Evergreen", "Maha", "Special",
                        "Authentic", "Rich", "Supreme", "Super", "Silver", "Diamond"
                };
                String[] stems = {
                        "Moong Dal", "Masoor Dal", "Chana Dal", "Urad Dal", "Mustard Oil",
                        "Groundnut Oil", "Sesame Oil", "Desi Ghee", "Malai Paneer", "Misti Doi",
                        "Salted Butter", "Bikaneri Bhujia", "Khatta Meetha", "Digestive Cookies", "Assam CTC",
                        "Filter Coffee", "Haldi Powder", "Jeera Seeds", "Dhania Powder", "Basmati Mogra",
                        "Sona Masoori", "Poha Thick", "Sooji Fine", "Besan Chana", "Ragi Flour",
                        "Jowar Flour", "Rock Salt", "Jaggery Cubes", "Almond Kernel", "Cashew W320"
                };
                String[] variants = {
                        "Reserve", "Gold", "Lite", "Family", "Value", "Refill",
                        "Pouch", "Jar", "Box", "Sachet", "Delite", "Craft"
                };
                String[] unitLabels = {"200 g", "500 g", "1 kg", "2 kg", "5 kg", "1 L"};

                StringBuilder prodCsv = new StringBuilder(1024 * 1024);
                for (int i = 0; i < PRODUCT_COUNT; i++) {
                    UUID id = UuidV7Generator.generate();
                    productIds.add(id);
                    UUID brandId = brandIds.get(i % BRAND_COUNT);
                    UUID catId = categoryIds.get(i % CATEGORY_COUNT);
                    String unit = unitLabels[i % unitLabels.length];
                    String name;
                    String desc;
                    int mrp;
                    int selling;
                    if (i % TARGET_STRIDE == 0) {
                        name = "Whole Wheat Chakki Atta " + unit + " Pack " + i;
                        desc = "Stoneground whole wheat chakki atta grocery staple " + i;
                        mrp = 6000 + ((i % 120) * 100);
                        selling = mrp - 500;
                    } else {
                        String adj = adjectives[i % adjectives.length];
                        String stem = stems[(i / adjectives.length) % stems.length];
                        String variant = variants[(i / (adjectives.length * stems.length)) % variants.length];
                        name = adj + " " + stem + " " + variant + " " + unit + " #" + i;
                        desc = "Indian supermarket grocery SKU " + adj + " " + stem + " batch " + i;
                        mrp = 5000 + ((i % 200) * 100);
                        selling = mrp - ((i % 15) * 100);
                    }
                    prodCsv.append(id).append(',')
                            .append("BENCH-SKU-").append(String.format("%06d", i)).append(',')
                            .append("890999").append(String.format("%07d", i)).append(',')
                            .append(name).append(',')
                            .append(desc).append(',')
                            .append(brandId).append(',')
                            .append(catId).append(',')
                            .append(mrp).append(',')
                            .append(selling).append(',')
                            .append(500).append(',')
                            .append(unit).append('\n');
                    if ((i + 1) % 25_000 == 0 || i == PRODUCT_COUNT - 1) {
                        copy.copyIn(
                                "COPY products (id, sku, barcode, name, description, brand_id, category_id, mrp_paise, selling_price_paise, gst_bps, unit_label) FROM STDIN (FORMAT CSV)",
                                new StringReader(prodCsv.toString())
                        );
                        prodCsv.setLength(0);
                    }
                }

                try (Statement stmt = conn.createStatement()) {
                    stmt.execute("""
                            UPDATE products p
                            SET search_vector =
                                setweight(to_tsvector('simple', coalesce(p.name, '')), 'A') ||
                                setweight(to_tsvector('simple', coalesce(b.name, '') || ' ' || coalesce(c.name, '')), 'B') ||
                                setweight(to_tsvector('simple', coalesce(p.unit_label, '') || ' ' || coalesce(p.description, '')), 'C')
                            FROM brands b, categories c
                            WHERE p.sku LIKE 'BENCH-SKU-%'
                              AND b.id = p.brand_id
                              AND c.id = p.category_id
                            """);
                }

                // 5. 350,000 Inventory rows (3-4 stores per product; prime TARGET_STRIDE guarantees every store carries target SKUs)
                StringBuilder invCsv = new StringBuilder(1024 * 1024);
                int invTotal = 0;
                for (int pIdx = 0; pIdx < PRODUCT_COUNT && invTotal < INVENTORY_COUNT; pIdx++) {
                    UUID prodId = productIds.get(pIdx);
                    int copies = (pIdx % 2 == 0) ? 4 : 3;
                    for (int sOffset = 0; sOffset < copies && invTotal < INVENTORY_COUNT; sOffset++) {
                        UUID invId = UuidV7Generator.generate();
                        inventoryIds.add(invId);
                        UUID storeId = storeIds.get((pIdx + sOffset) % STORE_COUNT);
                        int qty = 20 + (invTotal % 80);
                        int reserved = invTotal % 5;
                        String expiry = (invTotal % 5 == 0)
                                ? ""
                                : LocalDate.of(2027, 1, 1).plusDays(invTotal % 365).toString();
                        invCsv.append(invId).append(',')
                                .append(storeId).append(',')
                                .append(prodId).append(',')
                                .append(qty).append(',')
                                .append(reserved).append(',')
                                .append(5).append(',')
                                .append(expiry).append(',')
                                .append("A-").append(invTotal % 40).append('\n');
                        invTotal++;
                        if (invTotal % 50_000 == 0 || invTotal == INVENTORY_COUNT) {
                            copy.copyIn(
                                    "COPY inventory (id, store_id, product_id, quantity_on_hand, reserved_quantity, reorder_threshold, expiry_date, aisle_location) FROM STDIN (FORMAT CSV, NULL '')",
                                    new StringReader(invCsv.toString())
                            );
                            invCsv.setLength(0);
                        }
                    }
                }
                conn.commit();
            }

            long seedElapsedMs = System.currentTimeMillis() - seedStartMs;

            // Mandatory VACUUM ANALYZE on autoCommit = true connection
            try (Connection vacConn = dataSource.getConnection()) {
                vacConn.setAutoCommit(true);
                try (Statement stmt = vacConn.createStatement()) {
                    stmt.execute("VACUUM ANALYZE stores");
                    stmt.execute("VACUUM ANALYZE categories");
                    stmt.execute("VACUUM ANALYZE brands");
                    stmt.execute("VACUUM ANALYZE products");
                    stmt.execute("VACUUM ANALYZE inventory");
                }
            }

            UserEntity benchUser = userJpaRepository.saveAndFlush(new UserEntity(
                    "bench.admin@retailhigh.in",
                    "Benchmark Admin",
                    passwordHashingService.hash("BenchPass#2026!"),
                    UserRole.ADMIN,
                    null
            ));
            benchUserId = benchUser.getId();
            String adminToken = login(benchUser.getEmail(), "BenchPass#2026!");

            UUID targetStoreId = storeIds.getFirst();

            System.out.println("=== BENCHMARK DATASET SEEDED ===");
            System.out.printf("Seeded %d stores, %d categories, %d brands, %d products, %d inventory rows in %d ms%n",
                    STORE_COUNT, CATEGORY_COUNT, BRAND_COUNT, productIds.size(), inventoryIds.size(), seedElapsedMs);

            // Capture EXPLAIN (ANALYZE, BUFFERS) plans
            printExplain("EXACT_SKU",
                    "EXPLAIN (ANALYZE, BUFFERS) SELECT p.id, p.name FROM products p WHERE p.is_active = TRUE AND (p.sku = 'BENCH-SKU-054321' OR p.barcode = 'BENCH-SKU-054321') LIMIT 21");

            printExplain("FTS_STORE_PRICE",
                    String.format("""
                            EXPLAIN (ANALYZE, BUFFERS)
                            SELECT p.id, p.name, i.available_quantity
                            FROM products p
                            INNER JOIN inventory i ON i.product_id = p.id AND i.store_id = '%s' AND i.available_quantity > 0
                            WHERE p.is_active = TRUE
                              AND p.search_vector @@ websearch_to_tsquery('simple', 'whole wheat atta')
                              AND p.selling_price_paise BETWEEN 5000 AND 20000
                            ORDER BY p.selling_price_paise ASC, p.id ASC
                            LIMIT 21
                            """, targetStoreId));

            printExplainFuzzy("FUZZY_TRGM",
                    """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT p.id, p.name, ROUND(word_similarity('chakki aata', p.name)::numeric, 6) AS rank_score
                    FROM products p
                    WHERE p.is_active = TRUE
                      AND 'chakki aata' <% p.name
                    ORDER BY rank_score DESC, p.id DESC
                    LIMIT 21
                    """);

            printExplain("NEWEST_SORT",
                    """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT p.id, p.name, p.created_at
                    FROM products p
                    WHERE p.is_active = TRUE
                    ORDER BY p.created_at DESC, p.id DESC
                    LIMIT 21
                    """);

            printExplain("INVENTORY_EXPIRY_ASC",
                    String.format("""
                            EXPLAIN (ANALYZE, BUFFERS)
                            SELECT i.id, i.expiry_date, i.available_quantity
                            FROM inventory i
                            WHERE i.store_id = '%s'
                            ORDER BY i.expiry_date ASC NULLS LAST, i.id ASC
                            LIMIT 21
                            """, targetStoreId));

            // Warmup pass across all 15 stores and query modes
            for (int i = 0; i < 60; i++) {
                UUID st = storeIds.get(i % STORE_COUNT);
                productSearchRepository.search(UserRole.ADMIN, "BENCH-SKU-054321", "auto", false, null, null, null, false, null, null, "relevance", null, 20, null);
                productSearchRepository.search(UserRole.ADMIN, "whole wheat atta", "fts", false, null, null, st, true, 5000, 20000, "price_asc", null, 20, null);
                productSearchRepository.search(UserRole.ADMIN, "chakki aata", "fuzzy", true, null, null, null, false, null, null, "relevance", null, 20, null);
                inventoryRepository.list(st, null, false, "expiry_asc", null, 20, null);
            }

            List<LatencyStats> allStats = new ArrayList<>();

            // DB concurrency sweep across c=10, c=25, c=50 (HikariCP pool size = 10)
            for (int c : new int[]{10, 25, 50}) {
                int iters = c * 8;
                allStats.add(runConcurrentBench("DB_EXACT_SKU_c" + c, c, iters, idx -> {
                    String sku = String.format("BENCH-SKU-%06d", (idx * 397) % PRODUCT_COUNT);
                    var res = productSearchRepository.search(UserRole.ADMIN, sku, "auto", false, null, null, null, false, null, null, "relevance", null, 20, null);
                    assertThat(res.items()).hasSize(1);
                }));

                allStats.add(runConcurrentBench("DB_FTS_STORE_PRICE_c" + c, c, iters, idx -> {
                    UUID st = storeIds.get(idx % STORE_COUNT);
                    var res = productSearchRepository.search(UserRole.ADMIN, "whole wheat atta", "fts", false, null, null, st, true, 5000, 20000, "price_asc", null, 20, null);
                    assertThat(res.items()).isNotEmpty();
                }));

                allStats.add(runConcurrentBench("DB_FUZZY_TRGM_c" + c, c, iters, idx -> {
                    var res = productSearchRepository.search(UserRole.ADMIN, "chakki aata", "fuzzy", true, null, null, null, false, null, null, "relevance", null, 20, null);
                    assertThat(res.items()).isNotEmpty();
                }));

                allStats.add(runConcurrentBench("DB_INVENTORY_EXPIRY_c" + c, c, iters, idx -> {
                    UUID st = storeIds.get(idx % STORE_COUNT);
                    var res = inventoryRepository.list(st, null, false, "expiry_asc", null, 20, null);
                    assertThat(res.items()).isNotEmpty();
                }));
            }

            // Search sync job SKIP LOCKED claim benchmark (100 distinct pending brand jobs claimed by 25 concurrent workers)
            for (int i = 0; i < 100; i++) {
                jdbcTemplate.update(
                        """
                        INSERT INTO search_sync_jobs (id, entity_type, entity_id, status, next_retry_at, created_at, updated_at)
                        VALUES (?, 'BRAND', ?, 'pending', clock_timestamp(), clock_timestamp(), clock_timestamp())
                        """,
                        UuidV7Generator.generate(),
                        brandIds.get(i)
                );
            }
            allStats.add(runConcurrentBench("DB_SYNC_JOB_CLAIM_c25", 25, 100, idx -> {
                var claimed = syncJobRepository.claimNextJob("bench-worker-" + idx, 60);
                assertThat(claimed).isPresent();
            }));

            // Full HTTP API benchmarks at concurrency = 25 via real HTTP/TCP client
            String baseUrl = "http://127.0.0.1:" + port;
            LatencyStats apiExact = runConcurrentBench("API_EXACT_SKU_c25", 25, 150, idx -> {
                String sku = String.format("BENCH-SKU-%06d", (idx * 397) % PRODUCT_COUNT);
                HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/products?q=" + sku))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .GET()
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                assertThat(resp.statusCode()).isEqualTo(200);
            });
            allStats.add(apiExact);

            LatencyStats apiFts = runConcurrentBench("API_FTS_STORE_PRICE_c25", 25, 150, idx -> {
                UUID st = storeIds.get(idx % STORE_COUNT);
                HttpRequest req = HttpRequest.newBuilder(URI.create(
                                baseUrl + "/api/v1/products?q=whole+wheat+atta&mode=fts&store_id=" + st
                                        + "&in_stock_only=true&min_price_paise=5000&max_price_paise=20000&sort=price_asc&limit=20"))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .GET()
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                assertThat(resp.statusCode()).isEqualTo(200);
            });
            allStats.add(apiFts);

            LatencyStats apiFuzzy = runConcurrentBench("API_FUZZY_TRGM_c25", 25, 150, idx -> {
                HttpRequest req = HttpRequest.newBuilder(URI.create(
                                baseUrl + "/api/v1/products?q=chakki+aata&mode=fuzzy&fuzzy=true&limit=20"))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .GET()
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                assertThat(resp.statusCode()).isEqualTo(200);
            });
            allStats.add(apiFuzzy);

            LatencyStats apiInvList = runConcurrentBench("API_INVENTORY_LIST_EXPIRY_c25", 25, 150, idx -> {
                UUID st = storeIds.get(idx % STORE_COUNT);
                HttpRequest req = HttpRequest.newBuilder(URI.create(
                                baseUrl + "/api/v1/inventory?store_id=" + st + "&sort=expiry_asc&limit=20"))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .GET()
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                assertThat(resp.statusCode()).isEqualTo(200);
            });
            allStats.add(apiInvList);

            LatencyStats apiInvPatch = runConcurrentBench("API_INVENTORY_PATCH_c25", 25, 100, idx -> {
                UUID invId = inventoryIds.get(idx % 50);
                HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/inventory/" + invId))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .method("PATCH", HttpRequest.BodyPublishers.ofString("{\"quantity_delta\":1}"))
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                assertThat(resp.statusCode()).isEqualTo(200);
            });
            allStats.add(apiInvPatch);

            System.out.println("=== BENCHMARK LATENCY SUMMARY (ms) ===");
            System.out.println("JVM CPUs: " + Runtime.getRuntime().availableProcessors() + ", OS: " + System.getProperty("os.name") + " " + System.getProperty("os.arch") + ", HikariCP maxPoolSize=10");
            allStats.forEach(System.out::println);

            LatencyStats dbExactC25 = allStats.stream().filter(s -> s.name().equals("DB_EXACT_SKU_c25")).findFirst().orElseThrow();
            LatencyStats dbFtsC25 = allStats.stream().filter(s -> s.name().equals("DB_FTS_STORE_PRICE_c25")).findFirst().orElseThrow();
            LatencyStats dbFuzzyC25 = allStats.stream().filter(s -> s.name().equals("DB_FUZZY_TRGM_c25")).findFirst().orElseThrow();
            assertThat(dbExactC25.p95Ms()).isLessThan(40.0);
            assertThat(dbFtsC25.p95Ms()).isLessThan(40.0);
            assertThat(dbFuzzyC25.p95Ms()).isLessThan(60.0);
            assertThat(apiExact.p95Ms()).isLessThan(100.0);
            assertThat(apiFts.p95Ms()).isLessThan(100.0);
        } finally {
            // Clean up synthetic benchmark rows so local retailhigh DB remains pristine
            jdbcTemplate.update("DELETE FROM search_sync_jobs WHERE entity_id IN (SELECT id FROM brands WHERE slug LIKE 'bench-brand-%')");
            jdbcTemplate.update("DELETE FROM search_sync_jobs WHERE entity_id IN (SELECT id FROM categories WHERE slug LIKE 'bench-cat-%')");
            jdbcTemplate.update("DELETE FROM inventory WHERE store_id IN (SELECT id FROM stores WHERE code LIKE 'BENCH-ST-%')");
            jdbcTemplate.update("DELETE FROM products WHERE sku LIKE 'BENCH-SKU-%'");
            jdbcTemplate.update("DELETE FROM brands WHERE slug LIKE 'bench-brand-%'");
            jdbcTemplate.update("DELETE FROM categories WHERE slug LIKE 'bench-cat-%'");
            if (benchUserId != null) {
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", benchUserId);
            }
            jdbcTemplate.update("DELETE FROM stores WHERE code LIKE 'BENCH-ST-%'");
            try (Connection vacConn = dataSource.getConnection()) {
                vacConn.setAutoCommit(true);
                try (Statement stmt = vacConn.createStatement()) {
                    stmt.execute("VACUUM ANALYZE products");
                    stmt.execute("VACUUM ANALYZE inventory");
                    stmt.execute("VACUUM ANALYZE search_sync_jobs");
                }
            }
        }
    }

    private void printExplain(String label, String explainSql) {
        List<String> lines = jdbcTemplate.queryForList(explainSql, String.class);
        System.out.println("=== EXPLAIN " + label + " ===");
        lines.forEach(System.out::println);
    }

    private void printExplainFuzzy(String label, String explainSql) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (Statement s = conn.createStatement()) {
                s.execute("SELECT set_config('pg_trgm.word_similarity_threshold', '0.35', true)");
                var rs = s.executeQuery(explainSql);
                System.out.println("=== EXPLAIN " + label + " ===");
                while (rs.next()) {
                    System.out.println(rs.getString(1));
                }
            }
            conn.rollback();
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private LatencyStats runConcurrentBench(
            String name,
            int concurrency,
            int totalRequests,
            BenchAction action
    ) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Callable<Long>> tasks = new ArrayList<>(totalRequests);
        for (int i = 0; i < totalRequests; i++) {
            final int idx = i;
            tasks.add(() -> {
                assertThat(startGate.await(15, TimeUnit.SECONDS)).isTrue();
                long t0 = System.nanoTime();
                action.run(idx);
                return System.nanoTime() - t0;
            });
        }
        List<Future<Long>> futures = new ArrayList<>(totalRequests);
        for (Callable<Long> task : tasks) {
            futures.add(pool.submit(task));
        }
        startGate.countDown();
        double[] latenciesMs = new double[totalRequests];
        for (int i = 0; i < totalRequests; i++) {
            latenciesMs[i] = futures.get(i).get(60, TimeUnit.SECONDS) / 1_000_000.0;
        }
        pool.shutdown();
        Arrays.sort(latenciesMs);
        return new LatencyStats(
                name,
                concurrency,
                totalRequests,
                percentile(latenciesMs, 50),
                percentile(latenciesMs, 95),
                percentile(latenciesMs, 99),
                latenciesMs[totalRequests - 1]
        );
    }

    private static double percentile(double[] sorted, int pct) {
        int index = Math.min(sorted.length - 1, Math.max(0, (int) Math.ceil((pct / 100.0) * sorted.length) - 1));
        return sorted[index];
    }

    private String login(String email, String password) {
        byte[] bytes = restTestClient.post()
                .uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .returnResult()
                .getResponseBody();
        return jsonMapper.readTree(bytes).get("access_token").asString();
    }

    @FunctionalInterface
    interface BenchAction {
        void run(int idx) throws Exception;
    }

    record LatencyStats(
            String name,
            int concurrency,
            int count,
            double p50Ms,
            double p95Ms,
            double p99Ms,
            double maxMs
    ) {
        @Override
        public String toString() {
            return String.format("%s (c=%d, n=%d): p50=%.2f ms, p95=%.2f ms, p99=%.2f ms, max=%.2f ms",
                    name, concurrency, count, p50Ms, p95Ms, p99Ms, maxMs);
        }
    }
}
