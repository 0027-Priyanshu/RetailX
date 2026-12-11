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

### 1. Backend (`retailhigh-backend/`)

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

# Run all 48 backend unit & PostgreSQL integration tests (excludes @Tag("benchmark"))
./gradlew test --rerun-tasks

# Build executable JAR + run tests
./gradlew clean build

# Start API on http://localhost:8082 (Swagger UI: /swagger-ui.html)
./gradlew bootRun
```

**Spring Profiles & Initial Admin Bootstrap:**
- *(default)*: `127.0.0.1:5433/retailhigh`, HikariCP `max-pool-size=10`, Swagger UI enabled.
- `dev`: `DEBUG` logging for `com.retailhigh`, full Actuator health details, Swagger UI enabled.
- `prod`: HikariCP `max-pool-size=20` / `minimum-idle=10` / `connection-timeout=3000ms`, Swagger UI disabled, `health.show-details=never`, and `ProductionSafetyValidator` enforces non-empty DB credentials, distinct `>= 32`-byte HMAC secrets, and `RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED=false`.
- First-boot `ADMIN` creation (`AdminBootstrapRunner`) is disabled by default (`RETAILHIGH_BOOTSTRAP_ADMIN_ENABLED=false`) and guarded by a PostgreSQL transaction-scoped advisory lock when enabled in local/dev runs.

**Docker Compose (`retailhigh-backend/Dockerfile`, `docker-compose.yml`):**
A multi-stage non-root (`retailhigh:1001`) `Dockerfile` and `docker-compose.yml` (PostgreSQL 16 on host port `5434` + API on `8082`) are configured and statically audited, **but NOT runtime-verified** locally because Docker Desktop is unavailable on the development host:

```bash
cd retailhigh-backend
cp .env.example .env
# Populate JWT_HMAC_SECRET, CURSOR_HMAC_SECRET, and RETAILHIGH_DB_PASSWORD in .env
docker compose up -d --build
docker compose down
```

### 2. Android Client (`app/`)

Requires **Android SDK** (`compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`) and a running backend. Debug builds point to `http://10.0.2.2:8082/` (Android Emulator loopback to host `localhost:8082`) with an editable debug-only Server URL box on the Login screen (`src/debug/` permits HTTP cleartext strictly for `10.0.2.2`, `127.0.0.1`, and `localhost`).

```bash
# Run Android unit tests (16 tests across 7 classes) and assemble debug APK
./gradlew :app:testDebugUnitTest :app:assembleDebug

# Run connected instrumentation test on a connected emulator/device
./gradlew :app:connectedDebugAndroidTest
```

---

## Verification Summary (Re-Verified 2026-12-04)

- **Backend Unit & Integration Tests (`./gradlew test --rerun-tasks`):** **48 passed, 0 failed, 0 skipped** across 22 suites against PostgreSQL `16.16`.
- **Backend Scale Benchmark (`./gradlew benchmark --rerun-tasks`):** `BUILD SUCCESSFUL in 1m 49s` (100,000 products & 350,000 inventory rows); all 5 `c=25` HTTP API benchmarks `< 100 ms` p95 (`22.78–64.92 ms`); all `c=10` DB queries `< 40 ms` p95 (`2.91–17.16 ms`).
- **Android Unit Tests (`:app:testDebugUnitTest`):** **16 passed, 0 failed, 0 skipped** across 7 classes.
- **Android Emulator (`Medium_Phone_API_36.1`, API 36.1):** `ExampleInstrumentedTest` **1 passed**; all 9 screens, 3 roles (`ADMIN`, `STAFF`, `CUSTOMER`), Modern Emerald Light-Only UI, India locale formatting, and clean `logcat` verified interactively. *(Physical Android hardware testing and automated Espresso UI suites are **NOT VERIFIED** / not implemented.)*
- **Docker Compose & GitHub Actions CI:** `retailhigh-backend/Dockerfile`, `retailhigh-backend/docker-compose.yml`, and `.github/workflows/backend-ci.yml` are authored and audited; Docker Compose runtime is **`BLOCKED`** locally (Docker Desktop unavailable) and GitHub Actions CI is **`IMPLEMENTED BUT NOT VERIFIED`** until triggered on GitHub.
