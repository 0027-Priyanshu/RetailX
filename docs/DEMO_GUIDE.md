# Retailhigh — Local Setup & 3-Minute Live Demo Guide

This guide walks through local backend/Android setup and a repeatable end-to-end demonstration using synthetic development data and ephemeral environment secrets (zero hardcoded credentials).

---

## 1. Prerequisites & PostgreSQL Port Separation

- **Java 21** & **PostgreSQL 16** (with `citext` and `pg_trgm` extensions).
- **PostgreSQL Ports:**
  - `5433` — Local PostgreSQL 16 development/test database (`retailhigh`) and GitHub Actions CI service port.
  - `5434` — Default `docker-compose.yml` host port (`POSTGRES_HOST_PORT:-5434`) to avoid colliding with local PostgreSQL on `5433` or `5432`.

### Starting the Backend Locally

```bash
cd retailhigh-backend
cp .env.example .env

export SPRING_PROFILES_ACTIVE=dev
export RETAILHIGH_DB_URL=jdbc:postgresql://127.0.0.1:5433/retailhigh
# On macOS Homebrew PostgreSQL, set your local DB role (e.g. export RETAILHIGH_DB_USERNAME="$USER")
export RETAILHIGH_DB_USERNAME=<your-pg-user>
export RETAILHIGH_DB_PASSWORD=<your-pg-password>
export JWT_HMAC_SECRET=$(openssl rand -base64 32)
export CURSOR_HMAC_SECRET=$(openssl rand -base64 32)

# Ephemeral first-boot ADMIN (synthetic demo account; keep false in production)
export RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED=true
export RETAILHIGH_BOOTSTRAP_ADMIN_EMAIL=demo-admin@retailhigh.test
export RETAILHIGH_BOOTSTRAP_ADMIN_NAME="Demo Store Admin"
export RETAILHIGH_BOOTSTRAP_ADMIN_PASSWORD="<choose-a-strong-demo-password>"

./gradlew bootRun
```

Wait for `GET http://127.0.0.1:8082/api/v1/health` to return `{"status":"UP","service":"retailhigh"}`. Flyway (`classpath:db/migration`) automatically applies `V1`–`V4` on startup.

> **Docker Compose Note (`Dockerfile`, `docker-compose.yml`):** Container definitions are configured and statically audited (non-root user `retailhigh:1001`, PostgreSQL `16-alpine` on host port `5434`), **but NOT runtime-verified** on the development host because Docker Desktop is unavailable.

---

## 2. Minute 1 — Swagger UI & API Walkthrough

1. Open **`http://localhost:8082/swagger-ui.html`** (available in default and `dev` profiles; disabled in `prod`).
2. Call **`POST /api/v1/auth/login`** with `demo-admin@retailhigh.test` and your demo password; copy `access_token` into **Authorize** (`Bearer <token>`).
3. Create a store via **`POST /api/v1/stores`** (e.g., `code: "BLR-KOR-01"`, `name: "Retailhigh Koramangala"`, `pincode: "560034"`).
4. Create a brand (`POST /api/v1/brands`, e.g., `Aashirvaad`), category (`POST /api/v1/categories`, e.g., `Staples & Flours`), and product (`POST /api/v1/products`, e.g., `Aashirvaad Chakki Atta 5 kg`, `mrp_paise: 28500`, `selling_price_paise: 25900`, `gst_bps: 500`).
5. Create initial store inventory via **`POST /api/v1/inventory`** (`quantity_on_hand: 50`, `reserved_quantity: 5`, `reorder_threshold: 10`, `aisle_location: "Aisle-01"`).

---

## 3. Minute 2 — Android Emulator Live Walkthrough (`Modern Emerald UI` + India Locale)

1. Build and install the debug APK (`http://10.0.2.2:8082/` default for Android Emulator; physical device testing is **NOT VERIFIED**, though USB debugging can forward `127.0.0.1:8082` via `adb reverse tcp:8082 tcp:8082`):
   ```bash
   ./gradlew :app:assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
2. Launch **Retailhigh** on the emulator:
   - **Login Screen:** Sign in with `demo-admin@retailhigh.test` and your demo password.
   - **Dashboard:** Verify the Modern Emerald hero card (`ADMIN` role badge) and live brand, category, and low-stock counts.
   - **Products Tab:** Search `"atta"` (`FTS`), test a typo like `"chakki aata"` (`pg_trgm` fuzzy match), verify wholesale/retail pricing in INR (`₹1,25,000.00`, `₹259.00`), and tap a product to inspect **Product Details** (MRP, selling price, GST %, `DD/MM/YYYY, hh:mm:ss a IST` updated timestamp, and store availability).
   - **Inventory Tab:** Verify Indian quantity grouping (`1,22,500`), `DD/MM/YYYY` expiry (`30/06/2027`), adjust stock (`+10` on hand or reserve `+2`), and demonstrate optimistic concurrency (`expected_version` -> `409 VERSION_CONFLICT`) / insufficient stock error messaging.
   - **Admin Tab (Stores & Users):** Create/toggle a store in **Store Management**, or provision a `STAFF` / `CUSTOMER` user in **User Management**.

---

## 4. Minute 3 — RBAC, Background Search Sync & Session Security

1. Rename the brand via `PATCH /api/v1/brands/{brandId}` (`"Aashirvaad Select"`).
2. Inspect **`GET /api/v1/admin/search-sync-jobs`** to observe the `search_sync_jobs` entry created by the PostgreSQL trigger and completed by `SearchSyncWorker`.
3. In the Android **Profile** tab, click **Verify Backend Health** (`Status: UP • DD/MM/YYYY, hh:mm:ss a IST`), then tap **Sign Out All Devices** (`POST /api/v1/auth/logout` with `all_sessions=true`) to verify immediate token invalidation (`token_version` increment) and return to `LoginActivity`.
4. Optionally sign in as a `STAFF` user (4 bottom tabs; Admin hidden) or `CUSTOMER` user (3 bottom tabs; Inventory & Admin hidden, `expiry_date` redacted).
