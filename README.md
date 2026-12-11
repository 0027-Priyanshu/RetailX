# Retailhigh (`RetailX`) — Supermarket Search & Store-Scoped Inventory System

A full-stack Java supermarket **Product Discovery** and **Store-Scoped Inventory Management** platform consisting of:

1. **`retailhigh-backend/`** — Java 21 LTS / Spring Boot 4.2.0 / PostgreSQL 16 REST API with exact/FTS/fuzzy search, HMAC-signed keyset pagination, atomic inventory updates, RBAC + store isolation, and durable background search synchronization.
2. **`app/`** — Native Java 11 / Android Views + Material 3 client (`minSdk 24`, `compileSdk 37`) with a cohesive **Modern Emerald** Light-Only design system (`#F8F8F3` warm off-white canvas, `#FFFFFF` cards, `#087F5B` deep emerald accents), **India Locale Compliance** (`en-IN`, INR `₹` formatting such as `₹1,25,000.00`, Indian integer grouping `1,25,000`, `DD/MM/YYYY` dates, and `Asia/Kolkata` `IST` timestamps), Retrofit 3 + OkHttp 5 networking, `AndroidKeyStore` AES-256-GCM token storage, single-flight token refresh, and role-gated navigation (`ADMIN`, `STORE_MANAGER`, `STAFF`, `CUSTOMER`).

---

## Documentation Index

| Document | Purpose |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Backend & Android architecture, security, PostgreSQL 16 ER diagram (`V1`–`V4`), indexes, and triggers |
| [docs/API_REFERENCE.md](docs/API_REFERENCE.md) | Complete REST API contract, error codes, cursor pagination, and `PatchField` semantics |
| [docs/DEMO_GUIDE.md](docs/DEMO_GUIDE.md) | Environment setup, Spring profiles, and repeatable 3-minute live walkthrough (API + Android Emulator) |
| [docs/PERFORMANCE_REPORT.md](docs/PERFORMANCE_REPORT.md) | 100k-product / 350k-inventory scale benchmark + `EXPLAIN ANALYZE` + optimization results |
| [docs/FINAL_VERIFICATION_REPORT.md](docs/FINAL_VERIFICATION_REPORT.md) | Verification matrix, resolved code/security audit summary (`AUD-01`–`AUD-11`), and honest status ledger |

---

## Quick Start (Local Development)

### 1. One-Click Full-Stack Startup (Recommended)

Clicking **Run (`app`)** in Android Studio automatically runs the root Gradle task `:ensureBackendReady` synchronously before deploying the Android app:

1. **Preflight & Database:** Verifies Java 21, `retailhigh-backend/gradlew`, and PostgreSQL 16 on `127.0.0.1:5433` (`retailhigh` database, local user `$USER`). If Homebrew `postgresql@16` is stopped, `scripts/retailhigh-backend.sh` starts only `postgresql@16` (`5433`) and never touches PostgreSQL 17 (`5432`) or services on `8080`/`8081`.
2. **Persistent Local Secrets:** Auto-generates `JWT_HMAC_SECRET` and `CURSOR_HMAC_SECRET` once (only when missing) into git-ignored `retailhigh-backend/.env.local` (`chmod 600`) and reuses them across all restarts without printing secret values.
3. **Admin Preservation:** Checks `users` for an existing `ADMIN` account (`admin@retailhigh.com`). When one already exists, `RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED=false` preserves it untouched; on a brand-new empty DB, provide `RETAILHIGH_BOOTSTRAP_ADMIN_{EMAIL,NAME,PASSWORD}` in `retailhigh-backend/.env.local` or environment variables for first-boot creation.
4. **Backend Lifecycle & Health Gate:** Reuses an already-healthy Retailhigh backend on `8082`, or starts `./gradlew --no-daemon bootRun` (`SPRING_PROFILES_ACTIVE=dev`) in the background with PID/log tracking under `retailhigh-backend/build/dev-runtime/`, waiting for `http://127.0.0.1:8082/api/v1/health` HTTP `200` before Android Studio installs and launches `app`. If backend startup fails, `:ensureBackendReady` fails and aborts deployment.
5. **Development Sample Data (`dev` profile):** `DevSampleDataRunner` (`@Profile("dev")`, guarded against `prod`) runs idempotent natural-key checks inside a transaction and seeds missing Indian supermarket sample records (2 Bengaluru stores, 7 brands, 6 categories, 10 products, 20 store inventory records) without overwriting or deleting existing rows.

**Useful Commands & Fresh-Clone IDE Setup:**

```bash
# Check / start / stop only the Retailhigh backend (leaves PostgreSQL & other services running)
./scripts/retailhigh-backend.sh status
./gradlew :ensureBackendReady
./stop-retailhigh.sh

# Or double-click in macOS Finder to start backend + open Swagger UI (http://127.0.0.1:8082/swagger-ui.html)
open "Start Retailhigh.command"
```

> **Fresh Clone Note (`.idea/` is git-ignored):** In Android Studio, open **Run → Edit Configurations... → `app` → Before launch**, click **+** → **Run Gradle task**, select the root `RetailX` project and task `:ensureBackendReady`, and move it above **Gradle-aware Make** (it is already configured in the local `.idea/workspace.xml` on this machine).

### 2. Backend (`retailhigh-backend/`) — Manual & Test Commands

Requires **Java 21** and **PostgreSQL 16** (with `citext` and `pg_trgm` extensions available).

```bash
cd retailhigh-backend
cp .env.example .env

export SPRING_PROFILES_ACTIVE=dev
export RETAILHIGH_DB_URL=jdbc:postgresql://127.0.0.1:5433/retailhigh
export RETAILHIGH_DB_USERNAME=<your-pg-user>
export RETAILHIGH_DB_PASSWORD=<your-pg-password>
export JWT_HMAC_SECRET=$(openssl rand -base64 32)
export CURSOR_HMAC_SECRET=$(openssl rand -base64 32)

# Run isolated backend unit & PostgreSQL integration tests (targets 127.0.0.1:5433/retailhigh_test via Spring profile `test`, never touches `retailhigh`)
./gradlew test --rerun-tasks

# Build executable JAR + run tests
./gradlew clean build

# Start API on http://localhost:8082 (Swagger UI: /swagger-ui.html)
./gradlew bootRun
```

**Spring Profiles & Initial Admin Bootstrap:**
- *(default)*: `127.0.0.1:5433/retailhigh`, HikariCP `max-pool-size=10`, Swagger UI enabled.
- `test`: Activated automatically by `./gradlew test` and `./gradlew benchmark` via [`application-test.yml`](retailhigh-backend/src/test/resources/application-test.yml) (plus [`application-default.yml`](retailhigh-backend/src/test/resources/application-default.yml) test fallback); targets dedicated `127.0.0.1:5433/retailhigh_test` (`RETAILHIGH_TEST_DB_URL` / `RETAILHIGH_TEST_DB_USERNAME` / `RETAILHIGH_TEST_DB_PASSWORD`) so tests never read or modify the `retailhigh` development database.
- `dev`: `DEBUG` logging for `com.retailhigh`, full Actuator health details, Swagger UI enabled, and idempotent `DevSampleDataRunner` supermarket sample seeding.
- `prod`: HikariCP `max-pool-size=20` / `minimum-idle=10` / `connection-timeout=3000ms`, Swagger UI disabled, `health.show-details=never`, `DevSampleDataRunner` and `AdminBootstrapRunner` excluded (`@Profile("dev")` / `@Profile("!prod")`), and `ProductionSafetyValidator` (`@Profile("prod")`) enforces non-empty DB URL/username/password, `RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED=false`, and distinct decoded `JWT_HMAC_SECRET` and `CURSOR_HMAC_SECRET` key bytes (while `JwtProperties` / `CursorProperties` enforce valid Base64/Base64URL `>= 256`-bit non-degenerate secrets).
- First-boot `ADMIN` creation (`AdminBootstrapRunner`) is disabled by default (`RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED=false`), excluded from `prod` via `@Profile("!prod")`, and guarded by a PostgreSQL transaction-scoped advisory lock when enabled in local/dev runs.

**Docker Compose (`retailhigh-backend/Dockerfile`, `docker-compose.yml`):**
A multi-stage non-root (`retailhigh:1001`) `Dockerfile` and `docker-compose.yml` (PostgreSQL 16 on host port `5434` + API on `8082`) are configured and statically audited, **but NOT runtime-verified** locally because Docker Desktop is unavailable on the development host:

```bash
cd retailhigh-backend
cp .env.example .env
# Populate JWT_HMAC_SECRET, CURSOR_HMAC_SECRET, and RETAILHIGH_DB_PASSWORD in .env
docker compose up -d --build
docker compose down
```

### 3. Android Client (`app/`)

Requires **Android SDK** (`compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`) and a running backend. Debug builds point to `http://10.0.2.2:8082/` (Android Emulator loopback to host `localhost:8082`) with an editable debug-only Server URL box on the Login screen (`src/debug/` permits HTTP cleartext strictly for `10.0.2.2`, `127.0.0.1`, and `localhost`).

```bash
# Run Android unit tests (16 tests across 7 classes) and assemble debug APK
./gradlew :app:testDebugUnitTest :app:assembleDebug

# Run connected instrumentation test on a connected emulator/device
./gradlew :app:connectedDebugAndroidTest
```

---

## Verification Summary (Re-Verified 2026-12-11)

- **Isolated Backend Test Suite (`retailhigh_test`, 2026-12-11):** **52 passed, 0 failed, 0 skipped** across **23 suites** (verified cleanly with `--rerun-tasks`, including with `RETAILHIGH_DB_URL` pointed at `retailhigh`). Includes `DevSampleDataRunnerTests` (**3/3 passed**), `DatabaseConnectivityIntegrationTests` (asserting `current_database() == "retailhigh_test"`), `OpenApiActuatorAndProdSafetyTests` (**4/4 passed**, verifying `prod` context exclusions and `ProductionSafetyValidator`), and all concurrency/RBAC/catalogue/search integration suites using isolated `retailhigh_test` + per-test unique keys, leaving the real `retailhigh` development database and `admin@retailhigh.com` untouched.
- **Scale Benchmark (2026-12-04 baseline):** `./gradlew benchmark --rerun-tasks` **PASSED** (100k products / 350k inventory rows, all `c=25` HTTP p95 `< 100 ms`).
- **Android Unit Tests (`:app:testDebugUnitTest`):** **16 passed, 0 failed, 0 skipped** across 7 classes.
- **One-Click Android Studio Launch & Emulator E2E (`Medium_Phone`, `emulator-5554`):** Verified `:ensureBackendReady` cold start, healthy reuse across repeated `studio_deploy` runs (same backend PID reused), clean `stop-retailhigh.sh` shutdown, non-zero deploy abort on DB failure, persistent `chmod 600` `.env.local`, and live emulator display of Dashboard (`7` brands, `6` categories, `4` low-stock records), Product Search + Details (`₹` prices), Store Inventory, and Admin Stores (`BLR-KOR-01`, `BLR-IND-01`). *(Physical Android hardware testing and automated Espresso UI suites are **NOT VERIFIED** / not implemented.)*
- **Docker Compose & GitHub Actions CI:** `retailhigh-backend/Dockerfile`, `retailhigh-backend/docker-compose.yml`, and `.github/workflows/backend-ci.yml` are authored and audited; Docker Compose runtime is **`BLOCKED`** locally (Docker Desktop unavailable) and GitHub Actions CI is **`IMPLEMENTED BUT NOT VERIFIED`** until triggered on GitHub.
