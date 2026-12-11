# Retailhigh — Local Setup & 3-Minute Live Demo Guide

This guide covers one-click local startup and a repeatable end-to-end demonstration using the `dev` sample supermarket dataset and persistent local secrets (zero hardcoded credentials).

---

## 1. Prerequisites & PostgreSQL Port Separation

- **Java 21** & **PostgreSQL 16** (with `citext` and `pg_trgm` extensions).
- **PostgreSQL Ports:**
  - `5433` — Local PostgreSQL 16 development (`retailhigh`) and isolated test (`retailhigh_test`) databases, plus GitHub Actions CI service port.
  - `5434` — Default `docker-compose.yml` host port (`POSTGRES_HOST_PORT:-5434`) to avoid colliding with local PostgreSQL on `5433` or `5432`.
- **Backend Port Separation:** Retailhigh runs on **`8082`** (leaving unrelated services on `8080`/`8081` and PostgreSQL 17 on `5432` untouched).

### One-Click Startup Options

1. **Android Studio One-Click Launch (Full Stack):**
   - Click **Run (`app`)** in Android Studio. The `app` Run configuration executes `./gradlew :ensureBackendReady` (`scripts/retailhigh-backend.sh start`) synchronously before deploying the app.
   - `scripts/retailhigh-backend.sh`:
     - Verifies Java 21, `retailhigh-backend/gradlew`, and PostgreSQL 16 on `127.0.0.1:5433/retailhigh` (starting Homebrew `postgresql@16` only if stopped).
     - Generates `JWT_HMAC_SECRET` and `CURSOR_HMAC_SECRET` once into git-ignored `retailhigh-backend/.env.local` (`chmod 600`) and reuses them across restarts without printing values.
     - Checks `users` for an existing `ADMIN` account (`admin@retailhigh.com`). When one exists, `RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED=false` preserves it untouched. *(Only on a brand-new empty DB with zero `ADMIN` users, configure `RETAILHIGH_BOOTSTRAP_ADMIN_{EMAIL,NAME,PASSWORD}` once in `retailhigh-backend/.env.local`.)*
     - Reuses an already-healthy Retailhigh backend on `8082` or starts `bootRun` (`SPRING_PROFILES_ACTIVE=dev`) and waits for `GET http://127.0.0.1:8082/api/v1/health` HTTP `200`.
     - Runs `DevSampleDataRunner` (`@Profile("dev")`) to idempotently seed missing Indian supermarket sample records (`2` Bengaluru stores, `7` brands, `6` categories, `10` products, `20` inventory records) without overwriting existing data.

2. **Double-Click Backend + Swagger UI Launch (`macOS Finder` / Terminal):**
   ```bash
   open "Start Retailhigh.command"
   # Or via CLI:
   ./scripts/retailhigh-backend.sh status
   ./gradlew :ensureBackendReady
   ./stop-retailhigh.sh
   ```
   `Start Retailhigh.command` invokes `scripts/retailhigh-backend.sh start` and automatically opens `http://127.0.0.1:8082/swagger-ui.html`.

> **Docker Compose Note (`Dockerfile`, `docker-compose.yml`):** Container definitions are configured and statically audited (non-root user `retailhigh:1001`, PostgreSQL `16-alpine` on host port `5434`), **but NOT runtime-verified** on the development host because Docker Desktop is unavailable.

---

## 2. Minute 1 — Swagger UI & Read-First API Walkthrough

1. Open **`http://127.0.0.1:8082/swagger-ui.html`** (available in default and `dev` profiles; disabled in `prod`).
2. Verify service health (`GET /api/v1/health` -> `200 OK` `{"status":"UP","service":"retailhigh","timestamp":"..."}`).
3. Call **`POST /api/v1/auth/login`** with your existing `ADMIN` account (e.g. `admin@retailhigh.com` and its existing password) -> `200 OK` `AuthTokenResponse`; click **Authorize** and paste `access_token` (without adding `Bearer ` twice if Swagger adds the prefix).
4. Inspect the pre-seeded supermarket catalogue without mutating state:
   - **`GET /api/v1/stores?active_only=true`** -> `200 OK` listing `BLR-IND-01` (`Retailhigh Indiranagar`) and `BLR-KOR-01` (`Retailhigh Koramangala`).
   - **`GET /api/v1/brands?active_only=true`** & **`GET /api/v1/categories?active_only=true`** -> `200 OK` (`7` brands, `6` categories).
   - **`GET /api/v1/products?q=atta&mode=fts`** -> `200 OK` returning `Aashirvaad Shudh Chakki Atta 5 kg` (`SKU: ATTA-ASH-5KG`, `selling_price_paise: 25900`).
   - **`GET /api/v1/products?q=chakki%20aata&mode=fuzzy`** -> `200 OK` fuzzy trigram match.
   - **`GET /api/v1/inventory?low_stock_only=true`** -> `200 OK` showing `4` low-stock records across seeded stores.
5. *(Optional write demo)* If demonstrating creation, use unique non-seeded codes/SKUs so requests do not collide (`409 Conflict`) with `DevSampleDataRunner`'s `BLR-KOR-01` / `Aashirvaad` / `ATTA-ASH-5KG` records:
   - **`POST /api/v1/stores`** with `{"code":"BLR-JYN-99","name":"Retailhigh Jayanagar Demo","phone":"+91-80-41129999","address_line1":"11th Main Road","locality":"Jayanagar","city":"Bengaluru","district":"Bengaluru Urban","state":"Karnataka","pincode":"560011"}` -> `201 Created`.

---

## 3. Minute 2 — Android Emulator Live Walkthrough (`Modern Emerald UI` + India Locale)

1. Click **Run (`app`)** in Android Studio (or run `./gradlew :ensureBackendReady :app:assembleDebug` and install onto `emulator-5554`, which reaches host `127.0.0.1:8082` via `http://10.0.2.2:8082/`; physical device testing is **NOT VERIFIED**, though USB debugging can forward `adb reverse tcp:8082 tcp:8082`).
2. Walk through the app on the emulator:
   - **Login Screen:** Sign in with your existing `ADMIN` account (`admin@retailhigh.com`).
   - **Dashboard:** Verify the Modern Emerald hero card (`ADMIN` badge), `7` Active Brands, `6` Active Categories, and `Low-stock records visible: 4 (all stores)`.
   - **Products Tab:** Search `"atta"` (`Auto`/`Full-Text`) or `"chakki aata"` (`Fuzzy`), verify `₹` currency formatting (`₹259.00`, `₹399.00`), and tap `Aashirvaad Shudh Chakki Atta 5 kg` to inspect **Product Details** (`₹259.00`, `MRP ₹285.00`, `5% GST`, and `DD/MM/YYYY, hh:mm:ss a IST` updated timestamp).
   - **Inventory Tab:** Verify store inventory quantities (`Avail: 112`, `On hand: 120 | Reserved: 8 | Reorder <= 15`), `DD/MM/YYYY` expiry dates, and `Low stock` filtering.
   - **Admin Tab (Stores & Users):** View `Retailhigh Indiranagar` (`BLR-IND-01`) and `Retailhigh Koramangala` (`BLR-KOR-01`) under **Stores**, or inspect **Users**.

---

## 4. Minute 3 — RBAC, Background Search Sync & Session Security

1. Inspect **`GET /api/v1/admin/search-sync-jobs`** (`ADMIN` Bearer token -> `200 OK` `PagedResponse`) to explain trigger-enqueued background `search_sync_jobs` processing.
2. In the Android **Profile** tab, click **Verify Backend Health** (`Status: UP • DD/MM/YYYY, hh:mm:ss a IST`).
3. Demonstrate **Sign Out (This Device)** or **Sign Out All Devices** (`POST /api/v1/auth/logout` with `{"all_sessions":true}` + `Bearer <access_token>` -> `204 No Content`), verifying immediate `token_version` revocation and return to `LoginActivity`.
4. Optionally sign in as a `STAFF` user (4 bottom tabs; Admin hidden) or `CUSTOMER` user (3 bottom tabs; Inventory & Admin hidden, `expiry_date` redacted).
