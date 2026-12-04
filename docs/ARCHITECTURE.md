# Retailhigh (`RetailX`) — System & Database Architecture

---

## 1. Repository & Module Topology

`RetailX` hosts two decoupled Gradle projects under one workspace:

- **`retailhigh-backend/`** (Java 21 LTS, Spring Boot `4.2.0`, Gradle `9.9.1` Kotlin DSL): Modular REST monolith backed by PostgreSQL `16` (Flyway `V1`–`V4`).
- **`app/`** (Java 11, AGP `9.5.3`, Gradle `9.6.0`, XML Views + Material 3): Native Android client communicating with `/api/v1/*` over HTTPS (debug cleartext limited to loopback hosts in `src/debug/`).

---

## 2. Backend Modular Monolith (`retailhigh-backend/`)

```mermaid
flowchart TB
    Client["Android Client / Swagger UI / POS HTTP Client"]
    Security["Spring Security Filter Chain\n(JwtAuthenticationFilter + RestAuthenticationEntryPoint + RestAccessDeniedHandler)"]
    Controllers["Controllers (9)\nAuth, Health, Store, Brand, Category, Product, Inventory, AdminUser, AdminSearchSyncJob"]
    Services["@Transactional Services + StoreAccessGuard"]
    JPA["Spring Data JPA\n(Persistable UUIDv7 CRUD & Lookups)"]
    JDBC["NamedParameterJdbcTemplate\n(Search, Keyset Cursors, Atomic Inventory, Refresh Rotation, Job Leasing)"]
    Worker["SearchSyncWorker\n(@Scheduled 2s poll, 20s heartbeat, clock_timestamp() lease fencing)"]
    Pool["HikariCP Pool"]
    PG["PostgreSQL 16\n(Flyway V1-V4, CITEXT, GIN TSVECTOR, GIN pg_trgm, GENERATED available_quantity)"]

    Client -->|REST / JSON| Security
    Security --> Controllers
    Controllers --> Services
    Services --> JPA
    Services --> JDBC
    Worker --> JDBC
    JPA --> Pool
    JDBC --> Pool
    Pool --> PG
```

### 2.1 Hybrid Data Access & Core Primitives
- **Spring Data JPA (`open-in-view: false`, `ddl-auto: validate`, `hibernate.jdbc.time_zone: UTC`):** Handles entity CRUD (`StoreEntity`, `UserEntity`, `BrandEntity`, `CategoryEntity`, `ProductEntity`, `InventoryEntity`). All entities implement `Persistable<UUID>` with `@Transient private boolean isNew = true` and client-generated **UUIDv7** (`UuidV7Generator`) so Hibernate issues direct `INSERT`s without redundant `SELECT` checks and avoids B-tree index fragmentation.
- **Spring JDBC (`NamedParameterJdbcTemplate`):** Executes PostgreSQL-specific queries: weighted FTS + trigram search, keyset cursor pagination, atomic `INSERT ... ON CONFLICT DO NOTHING RETURNING` and `UPDATE ... RETURNING`, `SELECT ... FOR UPDATE` token locks, and `FOR UPDATE SKIP LOCKED` background job claims.
- **`PatchField<T>` Semantics:** Custom 3-state wrapper (`Omitted` / `Null` / `Value`) with a dedicated Jackson deserializer and SpringDoc `ModelConverter` (`OpenApiConfig`) for clean `PATCH` contracts.

### 2.2 Security & Authentication Pipeline
- **Password Hashing (`Argon2PasswordHashingService`):** BouncyCastle Argon2id (`m=65536 KiB`, `t=3`, `p=1`, 16B salt, 32B hash), timing-equalized with `DUMMY_ARGON2_HASH` on unknown/inactive emails (`AUD-07`).
- **Access Tokens (`JjwtAccessTokenService` + `JwtAuthenticationFilter`):** HS256 JWT (`900s` TTL, validated via `ProductionSafetyValidator` against distinct `>= 256`-bit Base64/Base64URL `JWT_HMAC_SECRET` and `CURSOR_HMAC_SECRET`). Every authenticated request verifies `users.is_active` and `users.token_version` in PostgreSQL so deactivation or `logout(all_sessions=true)` takes effect immediately.
- **Refresh Rotation & Replay Defense (`DefaultAuthService` + `RefreshTokenSessionJdbcRepository`):** Opaque 32-byte Base64URL refresh tokens stored solely as `SHA-256` hex digests (`token_hash`). Rotation locks the row via `SELECT ... FOR UPDATE OF r`. Reusing an already-revoked token revokes the entire `family_id` (`REPLAY_DETECTED`) and returns `RefreshResult.ReplayDetected` inside the `@Transactional(READ_COMMITTED)` service method so Spring **commits** the family revocation before `AuthController` throws `401 TOKEN_REUSE_DETECTED`.
- **Store Isolation (`StoreAccessGuard`):**
  - `ADMIN`: Cross-store access (`store_id` optional on lists/reads, required & validated active on `POST /api/v1/inventory`). No public `/register` endpoint exists; `AdminBootstrapRunner` and `POST /api/v1/admin/users` handle provisioning.
  - `STORE_MANAGER` & `STAFF`: Bound strictly to their assigned active `store_id` (`403 STORE_NOT_ASSIGNED`, `403 STORE_INACTIVE`, `403 STORE_ACCESS_DENIED`, and `404 INVENTORY_NOT_FOUND` anti-enumeration on foreign `inventoryId` lookups/patches).
  - `CUSTOMER`: Read-only catalogue/product search; `expiry_date` is redacted (`null`) in `store_availability`; `/api/v1/inventory/**` returns `403 FORBIDDEN`.

### 2.3 Product Search & Keyset Pagination
- **`ProductSearchJdbcRepository` (`mode = auto | exact | fts | fuzzy`):**
  - `exact`: Case-preserving NFC unique B-tree lookup on active `sku` or `barcode`.
  - `fts`: `websearch_to_tsquery('simple', :ftsQ)` over weighted `search_vector` (`GIN`, `fastupdate = off`) + `0.5` `ILIKE` prefix boost (`ts_rank_cd(..., 32)`).
  - `fuzzy`: `pg_trgm` `word_similarity` (`<%`, threshold `0.35`) over `idx_products_name_trgm_gin`.
  - `auto`: Cascades `exact -> fts -> fuzzy` fallback on page 1 (or forces `fuzzy` when `fuzzy=true`). Sets transaction-local `statement_timeout = '2000ms'` (combined into a single `set_config` call with `word_similarity_threshold` in fuzzy mode).
- **`CursorCodec`:** Signs `<base64url(payload)>.<base64url(HMAC-SHA256)>` (`v=1`, `ep`, `exp = 3600s`, `sort`, `dir`, `mode`, `fuzzy`, length-prefixed SHA-256 `qh` including `effective_store_id`) and verifies signatures in constant time.

### 2.4 Atomic Inventory & Background Search-Sync Worker
- **`POST /api/v1/inventory`:** Atomic `INSERT ... ON CONFLICT (store_id, product_id) DO NOTHING RETURNING *` (`409 INVENTORY_ALREADY_EXISTS` on duplicate).
- **`PATCH /api/v1/inventory/{inventoryId}`:** Single-statement `UPDATE ... RETURNING` with `lock_timeout = 1500ms`, `statement_timeout = 3000ms`, `BIGINT`-safe overflow checks (`0..2147483647`), `reserved <= quantity_on_hand`, and optional `expected_version`. Zero-row fallback query cleanly disambiguates `404 INVENTORY_NOT_FOUND`, `409 VERSION_CONFLICT`, `409 INSUFFICIENT_STOCK`, and `400 VALIDATION_ERROR`.
- **`SearchSyncWorker`:** Triggered by `V4` `AFTER UPDATE OF name` triggers on `brands` & `categories`. Polls every `2s`, sweeps expired poison jobs, claims via `FOR UPDATE OF j SKIP LOCKED`, processes `1,000`-row batches with `SET LOCAL retailhigh.defer_search_sync = 'on'`, renews `60s` leases every `20s` (aborting via `LeaseLostException` on loss), and retries with `min(900, 30 * 2^(attempts-1))` s exponential backoff.

---

## 3. PostgreSQL 16 Schema & ER Diagram (Flyway `V1`–`V4`)

```mermaid
erDiagram
    stores ||--o{ users : "assigned_to (ON DELETE RESTRICT)"
    stores ||--o{ inventory : "stocks (ON DELETE CASCADE)"
    users ||--o{ refresh_token_sessions : "owns (ON DELETE CASCADE)"
    categories ||--o{ categories : "parent_id (ON DELETE RESTRICT)"
    categories ||--o{ products : "categorizes (ON DELETE RESTRICT)"
    brands ||--o{ products : "brands (ON DELETE RESTRICT)"
    products ||--o{ inventory : "stocked_in (ON DELETE RESTRICT)"

    stores {
        UUID id PK
        VARCHAR_32 code UK
        VARCHAR_150 name
        VARCHAR_20 phone
        CITEXT email
        VARCHAR_200 address_line1
        VARCHAR_120 locality
        VARCHAR_100 city
        VARCHAR_100 district
        VARCHAR_100 state
        CHAR_6 pincode "CHECK ^[1-9][0-9]{5}$"
        VARCHAR_64 timezone "DEFAULT Asia/Kolkata"
        BOOLEAN is_active
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    users {
        UUID id PK
        CITEXT email UK
        VARCHAR_150 full_name
        TEXT password_hash "Argon2id"
        VARCHAR_32 role "ADMIN|STORE_MANAGER|STAFF|CUSTOMER"
        UUID store_id FK "NULL for ADMIN/CUSTOMER"
        BIGINT token_version "DEFAULT 1"
        BOOLEAN is_active
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    refresh_token_sessions {
        UUID id PK
        UUID user_id FK
        UUID family_id
        UUID jti UK
        CHAR_64 token_hash UK "SHA-256 hex"
        TIMESTAMPTZ expires_at
        TIMESTAMPTZ revoked_at
        VARCHAR_64 revocation_reason
        UUID replaced_by_jti
        TIMESTAMPTZ created_at
        TIMESTAMPTZ last_used_at
    }

    categories {
        UUID id PK
        VARCHAR_120 name
        VARCHAR_140 slug UK
        UUID parent_id FK "Not self"
        TEXT description
        BOOLEAN is_active
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    brands {
        UUID id PK
        VARCHAR_120 name UK
        VARCHAR_140 slug UK
        BOOLEAN is_active
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    products {
        UUID id PK
        VARCHAR_64 sku UK
        VARCHAR_64 barcode UK
        VARCHAR_255 name
        TEXT description
        UUID brand_id FK
        UUID category_id FK
        INTEGER mrp_paise "CHECK > 0"
        INTEGER selling_price_paise "CHECK > 0 AND <= mrp_paise"
        SMALLINT gst_bps "CHECK 0..2800"
        VARCHAR_40 unit_label
        NUMERIC_10_3 pack_size "CHECK > 0"
        BOOLEAN is_active
        TSVECTOR search_vector "Trigger-maintained"
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    inventory {
        UUID id PK
        UUID store_id FK
        UUID product_id FK
        INTEGER quantity_on_hand "CHECK >= 0"
        INTEGER reserved_quantity "CHECK >= 0 AND <= quantity_on_hand"
        INTEGER available_quantity "GENERATED (on_hand - reserved)"
        INTEGER reorder_threshold "CHECK >= 0"
        DATE expiry_date
        VARCHAR_64 aisle_location
        BIGINT version "Optimistic concurrency"
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    search_sync_jobs {
        UUID id PK
        VARCHAR_32 entity_type "BRAND|CATEGORY"
        UUID entity_id
        VARCHAR_24 status "pending|running|completed|failed"
        INTEGER attempts
        INTEGER max_attempts "DEFAULT 5"
        UUID last_processed_product_id
        INTEGER total_processed
        VARCHAR_128 lease_owner
        TIMESTAMPTZ lease_expires_at
        TIMESTAMPTZ next_retry_at
        TEXT last_error
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
        TIMESTAMPTZ completed_at
    }
```

### Key Database Extensions, Indexes & Triggers
- **Extensions:** `citext` (`V1`), `pg_trgm` (`V3`).
- **Unique & Coalescing Constraints:** `uq_inventory_store_product` on `inventory (store_id, product_id)`; `uq_sync_jobs_pending_entity` & `uq_sync_jobs_running_entity` partial unique indexes on `search_sync_jobs`.
- **Search & Inventory Indexes:**
  - `idx_products_search_vector_gin` (`GIN (search_vector) WITH (fastupdate = off)`) & `idx_products_name_trgm_gin` (`GIN (name gin_trgm_ops) WITH (fastupdate = off)`)
  - 5 partial active composite B-tree indexes (`is_active = TRUE`) on `products` (`category_id`, `brand_id`, `selling_price_paise`, `name`, `created_at DESC`)
  - `idx_inventory_store_avail_product` covering partial index (`INCLUDE (available_quantity, quantity_on_hand, reserved_quantity, expiry_date) WHERE available_quantity > 0`), plus `idx_inventory_store_expiry_id`, `idx_inventory_store_avail_id`, `idx_inventory_store_id_id`
- **Triggers (`V3` & `V4`):**
  - `products_search_vector_trg`: maintains weighted `'simple'` `TSVECTOR` (`A` = `name`, `B` = `brand + category`, `C` = `unit_label + description`), bypassed via `retailhigh.defer_search_sync = 'on'`.
  - `brands_name_search_sync_trg` / `categories_name_search_sync_trg`: enqueue/coalesce `search_sync_jobs` using `retailhigh_uuid_v7()` and `clock_timestamp()`.

---

## 4. Android Client Architecture (`app/`)

- **UI Screens (9 Screens, 3 Adapters, 3 Dialogs):** `LoginActivity`, `MainActivity` (edge-to-edge role-gated `BottomNavigationView`: 5 tabs for `ADMIN`, 4 for `STORE_MANAGER`/`STAFF`, 3 for `CUSTOMER`), `DashboardFragment`, `ProductSearchFragment`, `ProductDetailActivity`, `InventoryFragment` (+ `CreateInventoryDialog` & `PatchInventoryDialog` with `InventoryValidator`), `AdminHubFragment`, `StoreManagementFragment` (+ `StoreFormDialog`), `UserManagementFragment`, and `ProfileFragment`. *(Note: `lifecycle-viewmodel` is declared in Gradle while screens currently use `RetailhighApp`'s shared `ExecutorService` + main-thread `Handler`, and `SessionManager` uses `LiveData`.)*
- **Modern Emerald Light-Only Theme:** Enforced via `AppCompatDelegate.MODE_NIGHT_NO`, identical light `Theme.Material3.Light.NoActionBar` in `values/` & `values-night/`, and `elevationOverlayEnabled="false"` (`#F8F8F3` background, `#FFFFFF` cards, `#087F5B` emerald, `#DDF5EA` mint).
- **India Locale Compliance (`IndiaLocaleFormatter`):** API 24+ safe Indian `3,2,2` digit grouping (`₹1,25,000.00`, `1,22,500`), `DD/MM/YYYY` dates, and `Asia/Kolkata` (`IST`) timestamps parsing both UTC (`Z`) and `+05:30` API strings.
- **Secure Token Persistence (`KeystoreTokenStorage`):** Encrypts tokens & session metadata using `AES/GCM/NoPadding` (`256`-bit key in `AndroidKeyStore`, `12`-byte random IV, `128`-bit tag) stored in `SharedPreferences`.
- **Single-Flight Refresh (`NetworkClient`, `AuthHeaderInterceptor`, `TokenAuthenticator`):** Uses `synchronized (refreshLock)` + a separate `refreshOnlyApi` OkHttpClient (no authenticator), replays **only idempotent `GET`/`HEAD`** requests, and clears storage via `SessionManager` `LiveData` on `401` / `TOKEN_REUSE_DETECTED`.
- **Debug vs. Release Security:** `src/debug/res/xml/network_security_config.xml` allows HTTP cleartext **strictly** for `10.0.2.2`, `127.0.0.1`, and `localhost`; release builds enforce HTTPS-only and enable R8 optimization (`keepRules/rules.keep`).
