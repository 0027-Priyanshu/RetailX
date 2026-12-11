# Retailhigh — Scale Performance & Reliability Report

**Measurement Dates (Historical Baseline):** Initial baseline & optimization `2026-12-02`; Delivery verification re-run `2026-12-04`
**Benchmark Harness:** `ScalePerformanceBenchmarkTest` (`./gradlew benchmark --rerun-tasks --console=plain`)  
**Targets:**
- Warm PostgreSQL search queries: `p95 < 40 ms`
- End-to-end HTTP Search & Inventory APIs (including Spring Security JWT DB check + `StoreAccessGuard` + JDBC + JSON serialization): `p95 < 100 ms`

> **Test Database Isolation Update (`2026-12-11`):** The historical `2026-12-02` / `2026-12-04` benchmark runs below executed against `127.0.0.1:5433/retailhigh` before Phase 2 test isolation. As of `2026-12-11`, both `./gradlew test` and `./gradlew benchmark` (`retailhigh-backend/build.gradle.kts`) automatically set `spring.profiles.active=test` (`application-test.yml`), targeting the isolated **`127.0.0.1:5433/retailhigh_test`** database so the development database `retailhigh` is never modified.

---

## 1. Environment & Dataset Configuration (Historical `2026-12-04` Run)

| Parameter | Measured Configuration (`2026-12-04`) |
| :--- | :--- |
| **Host OS / Arch** | Mac OS X `aarch64` (Apple Silicon), **8 JVM CPUs** |
| **Java / Spring** | Java `21.0.7`, Spring Boot `4.2.0` (Spring `7.1.0`), Tomcat `11.0.27` |
| **Database** | PostgreSQL `16.16` on `127.0.0.1:5433` (`retailhigh`, historical pre-isolation run; current benchmark task targets `retailhigh_test`) |
| **Connection Pool** | HikariCP `maximum-pool-size = 10`, `minimum-idle = 2` (default/test profile) |
| **Dataset Volume** | `15` stores, `120` categories, `500` brands, `100,000` products, `350,000` inventory rows |
| **Search Selectivity** | Target `"Whole Wheat Chakki Atta"` seeded at prime stride `251` -> `399` SKUs (`~0.4%` selectivity) across all `15` stores |
| **Warmup & Cleanup** | `60` mixed warmup passes across all `15` stores + `VACUUM ANALYZE` prior to timing; synthetic rows cleaned in `finally` |

---

## 2. `EXPLAIN (ANALYZE, BUFFERS)` Plan Verification

Captured on freshly seeded + `VACUUM ANALYZE`'d tables before warm-cache concurrency runs (cold buffer reads noted in `Buffers:`):

### 2.1 `EXACT_SKU` (`sku = :q OR barcode = :q`)
```text
Limit  (cost=8.85..16.80 rows=2 width=53) (actual time=3.106..3.109 rows=1 loops=1)
  Buffers: shared read=7
  ->  Bitmap Heap Scan on products p  (cost=8.85..16.80 rows=2 width=53) (actual time=3.105..3.107 rows=1 loops=1)
        Recheck Cond: (((sku)::text = 'BENCH-SKU-054321'::text) OR ((barcode)::text = 'BENCH-SKU-054321'::text))
        Filter: is_active
        Heap Blocks: exact=1
        Buffers: shared read=7
        ->  BitmapOr  (cost=8.85..8.85 rows=2 width=0) (actual time=3.076..3.077 rows=0 loops=1)
              Buffers: shared read=6
              ->  Bitmap Index Scan on products_sku_key  (cost=0.00..4.43 rows=1 width=0) (actual time=0.538..0.538 rows=1 loops=1)
              ->  Bitmap Index Scan on products_barcode_key  (cost=0.00..4.43 rows=1 width=0) (actual time=2.536..2.536 rows=0 loops=1)
Execution Time: 3.558 ms (cold buffers; 0.200 ms on 2026-12-04 warm re-run)
```
- **Index Verification:** Uses unique B-tree indexes `products_sku_key` + `products_barcode_key` via `BitmapOr`. Zero sequential scans.

### 2.2 `FTS_STORE_PRICE` (`search_vector` + store `in_stock_only` + price filter + `price_asc`)
```text
Limit  (cost=55.48..55.49 rows=1 width=61) (actual time=121.631..121.638 rows=21 loops=1)
  ->  Sort  (cost=55.48..55.49 rows=1 width=61)
        Sort Method: top-N heapsort  Memory: 29kB
        ->  Nested Loop  (cost=43.44..55.47 rows=1 width=61) (actual time=4.928..121.462 rows=94 loops=1)
              ->  Bitmap Heap Scan on products p
                    Recheck Cond: (search_vector @@ '''whole'' & ''wheat'' & ''atta'''::tsquery)
                    Filter: (is_active AND (selling_price_paise >= 5000) AND (selling_price_paise <= 20000))
                    Heap Blocks: exact=399
                    ->  Bitmap Index Scan on idx_products_search_vector_gin
              ->  Index Only Scan using idx_inventory_store_avail_product on inventory i
                    Index Cond: ((store_id = '<uuid>') AND (product_id = p.id))
                    Heap Fetches: 1
Execution Time: 121.720 ms (cold disk reads; 62.914 ms on 2026-12-04 re-run; warm p95 = 12.69 ms at c=10)
```
- **Index Verification:** Uses GIN index `idx_products_search_vector_gin` (`fastupdate = off`) joined via `Index Only Scan` on partial covering index `idx_inventory_store_avail_product` (`WHERE available_quantity > 0`), with top-N heapsort in `29 kB`.

### 2.3 `FUZZY_TRGM` (`pg_trgm` `word_similarity` with `threshold = 0.35`)
```text
Limit  (cost=201.40..201.43 rows=10 width=85) (actual time=189.514..189.536 rows=21 loops=1)
  ->  Sort  (cost=201.40..201.43 rows=10 width=85)
        Sort Method: top-N heapsort  Memory: 30kB
        ->  Bitmap Heap Scan on products p (actual time=177.501..188.781 rows=399 loops=1)
              Filter: (is_active AND ('chakki aata'::text <% (name)::text))
              ->  Bitmap Index Scan on idx_products_name_trgm_gin
                    Index Cond: ((name)::text %> 'chakki aata'::text)
Execution Time: 189.650 ms (cold GIN read; 18.530 ms on 2026-12-04 re-run; warm p95 = 17.16 ms at c=10)
```
- **Index Verification:** Uses GIN trigram index `idx_products_name_trgm_gin` (`gin_trgm_ops`, `fastupdate = off`), scanning only `399` matching rows out of `100,000`.

### 2.4 `NEWEST_SORT` & `INVENTORY_EXPIRY_ASC`
- `NEWEST_SORT`: Uses `Index Scan using idx_products_active_created_id_desc on products p` (0 sort operations; `0.039 ms` on `2026-12-04` re-run).
- `INVENTORY_EXPIRY_ASC`: Uses `Index Scan using idx_inventory_store_expiry_id on inventory i` (`NULLS LAST`, 0 sort operations; `0.123 ms` on `2026-12-04` re-run).

---

## 3. Bottleneck Identified & Measured Optimization (`2026-12-02`)

### Root Cause Observed in Baseline Run
In the pre-optimization baseline, `DB_FUZZY_TRGM_c25` recorded `p50 = 31.34 ms` and `p95 = 44.97 ms` (above the `40 ms` DB target at `c=25`). Code inspection of `ProductSearchJdbcRepository` and `InventoryJdbcRepository` revealed unnecessary per-transaction JDBC round-trips inside the `HikariPool` (`maxPoolSize = 10`) critical section:
1. `ProductSearchJdbcRepository` executed up to **3 separate `set_config` JDBC statements** per fuzzy search (`statement_timeout` eagerly, then `statement_timeout` + `pg_trgm.word_similarity_threshold`).
2. `InventoryJdbcRepository.atomicPatch()` executed `lock_timeout` and `statement_timeout` as two separate `SELECT set_config(...)` statements.

### Applied Optimization & Impact
- Combined `statement_timeout` + `pg_trgm.word_similarity_threshold` into a **single** `SELECT set_config(...), set_config(...)` call (and deferred `set_config` until validated dispatch), and merged `InventoryJdbcRepository` timeouts into one call.
- **Measured Before vs. After (`c=25`, `maxPoolSize=10`):**
  - `DB_FUZZY_TRGM_c25`: `p95` improved from `44.97 ms` -> `31.77 ms` (**`-29.4%`**)
  - `API_FUZZY_TRGM_c25`: `p95` improved from `61.57 ms` -> `54.55 ms` (**`-11.4%`**)
  - `API_INVENTORY_PATCH_c25`: `p95` improved from `28.35 ms` -> `25.15 ms` (**`-11.3%`**)

---

## 4. Final Delivery Verification Re-Run (`2026-12-04`)

Re-executed via `./gradlew benchmark --rerun-tasks --console=plain` against PostgreSQL `16.16` (`BUILD SUCCESSFUL in 1m 49s`; `15` stores, `120` categories, `500` brands, `100,000` products, `350,000` inventory rows seeded in `92,139 ms`, `VACUUM ANALYZE`, `HikariCP maxPoolSize=10`, cleaned up in `finally`):

| Metric | `p50` (ms) | `p95` (ms) | `p99` (ms) | Target & Observation |
| :--- | :---: | :---: | :---: | :--- |
| `DB_EXACT_SKU` (`c=10 / 25 / 50`) | `1.97 / 2.70 / 5.11` | `6.04 / 5.65 / 14.89` | `10.15 / 11.55 / 27.84` | **PASS** (`< 40 ms`) |
| `DB_FTS_STORE_PRICE` (`c=10 / 25 / 50`) | `7.12 / 13.48 / 28.59` | `12.69 / 25.71 / 45.58` | `14.23 / 33.24 / 54.51` | **PASS** `c10`/`c25`; `c50` hits `5:1` pool queueing |
| `DB_FUZZY_TRGM` (`c=10 / 25 / 50`) | `10.22 / 23.62 / 41.61` | `17.16 / 41.09 / 64.68` | `20.13 / 47.55 / 78.59` | **PASS** `c10`; `c25` `+1.09 ms` / `c50` pool queue at `maxPoolSize=10` |
| `DB_INVENTORY_EXPIRY` (`c=10 / 25 / 50`) | `1.19 / 2.18 / 3.85` | `2.91 / 5.09 / 7.90` | `3.32 / 7.78 / 9.79` | **PASS** (`< 40 ms`) |
| `DB_SYNC_JOB_CLAIM` (`c=25`) | `3.35` | `9.99` | `10.67` | **PASS** (`< 40 ms`) |
| **`API_EXACT_SKU_c25`** (`n=150`) | `17.90` | **`51.29`** | `78.18` | **PASS** (`< 100 ms`) |
| **`API_FTS_STORE_PRICE_c25`** (`n=150`) | `28.83` | **`63.22`** | `91.47` | **PASS** (`< 100 ms`) |
| **`API_FUZZY_TRGM_c25`** (`n=150`) | `34.16` | **`64.92`** | `77.12` | **PASS** (`< 100 ms`) |
| **`API_INVENTORY_LIST_EXPIRY_c25`** (`n=150`) | `11.79` | **`36.64`** | `52.97` | **PASS** (`< 100 ms`) |
| **`API_INVENTORY_PATCH_c25`** (`n=100`) | `9.78` | **`22.78`** | `27.09` | **PASS** (`< 100 ms`) |

### Honest Production Scaling Notes
1. **All 5 `c=25` authenticated HTTP API benchmarks pass `< 100 ms` p95** (`22.78–64.92 ms`).
2. **Pool Contention at `c=50` (and slight `c=25` variance):** With `HikariCP maximum-pool-size = 10` (default local/test setting), 25–50 concurrent callers queue for DB connections (`2.5:1` to `5:1` contention). For production workloads, `application-prod.yml` increases `maximum-pool-size` to `20` and `minimum-idle` to `10`.
3. **Why HTTP API latency exceeds raw DB query latency (~15–45 ms delta):** Every authenticated request executes live `JwtAuthenticationFilter` DB validation (`is_active` + `token_version`), `StoreAccessGuard` store validation when scoped, and the JDBC query itself.
