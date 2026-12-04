# Retailhigh REST API Reference (`v1`)

Base Path: `/api/v1`  
Interactive Docs (default/`dev` profiles only): `GET /swagger-ui.html` and `GET /v3/api-docs`  
Timestamps: Returned in `Asia/Kolkata` (`+05:30`) ISO-8601 format (except `GET /api/v1/health`, which returns UTC `Instant`).

---

## 1. Conventions: Auth, Errors, Pagination, `PatchField`

- **Authentication:** `Authorization: Bearer <access_token>` (HS256 JWT, `900s` TTL).
- **Roles:** `ADMIN`, `STORE_MANAGER`, `STAFF`, `CUSTOMER` (no public `/register` endpoint).
- **Standard Error Envelope (`ApiErrorResponse`):**
  ```json
  {
    "timestamp": "2026-12-02T15:30:00+05:30",
    "status": 409,
    "error_code": "INSUFFICIENT_STOCK",
    "message": "Requested adjustment exceeds available stock",
    "path": "/api/v1/inventory/019...",
    "trace_id": "a71c9f...",
    "field_errors": []
  }
  ```
- **Paged Envelope (`PagedResponse<T>`):** `{ "items": [...], "next_cursor": "<hmac-token|null>", "has_more": true|false }` (note `StoreController` / `ProductController` / `InventoryController` / `AdminSearchSyncJobController` serialize `PagedResponse` with `items`, `next_cursor`, `has_more`). Cursors expire after `3600s` and bind to endpoint, sort, direction, search mode, and canonical query/store hash.
- **`PatchField<T>` Semantics (`PATCH` endpoints):**
  - **Omitted JSON key:** Keep existing value unchanged.
  - **Explicit `null`:** Clear nullable field (or `400 VALIDATION_ERROR` on non-nullable fields).
  - **Non-null value:** Validate and apply new value.
  - Empty `PATCH` body (`{}`) returns `400 VALIDATION_ERROR`.

---

## 2. Health & Authentication

| Method & Endpoint | Auth | Request / Params | Success | Error Codes |
|---|---|---|---|---|
| `GET /api/v1/health` | Public | — | `200` `{ "status": "UP", "service": "retailhigh", "timestamp": "..." }` | — |
| `GET /actuator/health` | Public | — | `200` Spring Actuator health (`show-details: never` in `prod`) | — |
| `POST /api/v1/auth/login` | Public | `{ "email", "password" }` | `200` `AuthTokenResponse` (`access_token`, `refresh_token`, `token_type`, `expires_in_seconds`, `user`) | `400 VALIDATION_ERROR`, `401 INVALID_CREDENTIALS` |
| `POST /api/v1/auth/refresh` | Public | `{ "refresh_token" }` | `200` Rotated `AuthTokenResponse` | `400 VALIDATION_ERROR`, `401 INVALID_REFRESH_TOKEN`, `401 TOKEN_REUSE_DETECTED` |
| `POST /api/v1/auth/logout` | Public (`all_sessions=false`) / Bearer (`all_sessions=true`) | `{ "refresh_token?", "all_sessions": false }` (`refresh_token` required when `all_sessions=false`) | `204 No Content` | `400 VALIDATION_ERROR`, `401 UNAUTHORIZED` |

---

## 3. Store Management (`/api/v1/stores`) — `ADMIN` Only

| Method & Endpoint | Params / Body | Success | Error Codes |
|---|---|---|---|
| `POST /api/v1/stores` | `{ "code", "name", "phone", "email?", "address_line1", "address_line2?", "landmark?", "locality", "city", "district", "state", "pincode" (6-digit Indian `^[1-9][0-9]{5}$`), "timezone?" (default `Asia/Kolkata`), "is_active?" }` | `201 Created` (`Location` + `StoreResponse`) | `400 VALIDATION_ERROR`, `401`, `403`, `409 DUPLICATE_STORE_CODE` |
| `GET /api/v1/stores` | `?active_only=&city=&q=&sort=name_asc\|created_at_desc\|id_asc&dir=&limit=20&cursor=` | `200 OK` `PagedResponse<StoreResponse>` | `400` (invalid sort/dir/limit/cursor), `401`, `403` |
| `GET /api/v1/stores/{storeId}` | Path `storeId` (UUID) | `200 OK` `StoreResponse` | `401`, `403`, `404 STORE_NOT_FOUND` |
| `PATCH /api/v1/stores/{storeId}` | `PatchField` updates for `code`, `name`, `phone`, `email`, `address_line1`, `address_line2`, `landmark`, `locality`, `city`, `district`, `state`, `pincode`, `timezone`, `is_active` | `200 OK` `StoreResponse` | `400 VALIDATION_ERROR`, `401`, `403`, `404 STORE_NOT_FOUND`, `409 DUPLICATE_STORE_CODE` |

---

## 4. Catalogue: Brands, Categories & Products

### Brands (`/api/v1/brands`)
- `GET /api/v1/brands?active_only=true&q=` *(All authenticated roles)* -> `200 OK` `{ "items": [BrandResponse] }`
- `POST /api/v1/brands` *(ADMIN)* `{ "name", "slug", "is_active?" }` -> `201 Created` (`409` on duplicate name/slug)
- `PATCH /api/v1/brands/{brandId}` *(ADMIN)* `PatchField` (`name`, `slug`, `is_active`) -> `200 OK` (renaming `name` triggers async `search_sync_jobs`)

### Categories (`/api/v1/categories`)
- `GET /api/v1/categories?parent_id=&active_only=true` *(All authenticated roles)* -> `200 OK` `{ "items": [CategoryResponse] }`
- `POST /api/v1/categories` *(ADMIN)* `{ "name", "slug", "parent_id?", "description?", "is_active?" }` -> `201 Created` (`422 INVALID_REFERENCE` if `parent_id` does not exist)
- `PATCH /api/v1/categories/{categoryId}` *(ADMIN)* `PatchField` (`name`, `slug`, `parent_id`, `description`, `is_active`) -> `200 OK` (rejects self-parenting and multi-hop cycles with `400`; `422 INVALID_REFERENCE` if `parent_id` missing; renaming `name` triggers `search_sync_jobs`)

### Products & Search (`/api/v1/products`)
- `POST /api/v1/products` *(ADMIN)*:
  - Body: `{ "sku", "barcode?", "name", "description?", "brand_id", "category_id", "mrp_paise" (>0), "selling_price_paise" (>0, <= mrp_paise), "gst_bps" (0..2800), "unit_label", "pack_size?", "is_active?" }`
  - Returns `201 Created` `ProductResponse`, or `409` on duplicate `sku`/`barcode`, `422 INVALID_REFERENCE` on missing `brand_id`/`category_id`.
- `PATCH /api/v1/products/{productId}` *(ADMIN)*: Partial `PatchField` update; synchronously updates `search_vector` (`404 PRODUCT_NOT_FOUND`, `422 INVALID_REFERENCE` on missing brand/category).
- `GET /api/v1/products/{productId}?store_id=` *(All authenticated roles)*:
  - Returns `ProductResponse` (with `store_availability` scoped to `effective_store_id`). `CUSTOMER` receives `expiry_date` omitted (`null`).
  - `STAFF`/`STORE_MANAGER` auto-scoped to assigned store (`403 STORE_ACCESS_DENIED` on foreign `store_id`).
- `GET /api/v1/products` *(All authenticated roles)*:
  - Query params: `q`, `mode` (`auto`, `exact`, `fts`, `fuzzy`), `fuzzy` (`true`/`false`), `category_id`, `brand_id`, `store_id`, `in_stock_only`, `min_price_paise`, `max_price_paise`, `sort` (`relevance`, `price_asc`, `price_desc`, `newest`, `name_asc`, `expiry_asc`), `dir` (`asc`/`desc`, must match fixed direction on `*_asc`/`*_desc`), `limit` (`1..100`), `cursor`.
  - `in_stock_only=true` or `sort=expiry_asc` requires an effective `store_id` (`400 STORE_ID_REQUIRED` if missing for `ADMIN`/`CUSTOMER`).

---

## 5. Store-Scoped Inventory (`/api/v1/inventory`)

Allowed roles: `ADMIN`, `STORE_MANAGER`, `STAFF`. (`CUSTOMER` receives `403 FORBIDDEN`.)

- `POST /api/v1/inventory`:
  - Body: `{ "store_id?" (required for ADMIN; auto-scoped/must match for STAFF/STORE_MANAGER), "product_id", "quantity_on_hand" (>=0), "reserved_quantity?" (>=0, <= quantity_on_hand, default 0), "reorder_threshold?" (>=0, default 10), "expiry_date?", "aisle_location?" (max 64 chars) }`
  - Returns `201 Created` (`InventoryResponse`, initial `version = 0`).
  - Errors: `400` (`STORE_ID_REQUIRED` / invalid quantities), `403` (`STORE_NOT_ASSIGNED`, `STORE_INACTIVE`, `STORE_ACCESS_DENIED`), `404` (`STORE_NOT_FOUND`, `PRODUCT_NOT_FOUND`), `409 INVENTORY_ALREADY_EXISTS`, `422 STORE_INACTIVE` (`ADMIN` targeting inactive store).
- `GET /api/v1/inventory?store_id=&product_id=&low_stock_only=false&sort=id_asc|expiry_asc|available_asc&dir=&limit=20&cursor=`:
  - Returns `200 OK` `PagedResponse<InventoryResponse>`.
- `GET /api/v1/inventory/{inventoryId}`:
  - Returns `200 OK` `InventoryResponse`, or `404 INVENTORY_NOT_FOUND` for both nonexistent IDs and foreign-store inventory (anti-disclosure).
- `PATCH /api/v1/inventory/{inventoryId}`:
  - Body (`PatchField` semantics): `{ "quantity_delta?", "reserved_delta?", "reorder_threshold?", "expiry_date?", "aisle_location?" (enforced max 64 chars), "expected_version?" }`
  - Returns `200 OK` updated `InventoryResponse` (increments `version`), or `400 VALIDATION_ERROR`, `404 INVENTORY_NOT_FOUND`, `409 VERSION_CONFLICT`, `409 INSUFFICIENT_STOCK`.

---

## 6. Admin Endpoints (`/api/v1/admin/**`) — `ADMIN` Only

- `POST /api/v1/admin/users`:
  - Body: `{ "email", "full_name", "password" (10..128 chars), "role", "store_id?" (required for STAFF/STORE_MANAGER; forbidden for ADMIN/CUSTOMER) }`
  - Returns `201 Created` `UserResponse`, `409 DUPLICATE_EMAIL`, or `422 INVALID_STORE` if referenced `store_id` does not exist.
- `PATCH /api/v1/admin/users/{userId}`:
  - Body (`PatchField`): `{ "full_name?", "role?", "store_id?", "is_active?" }`
  - Changing `role`, `store_id`, or `is_active=false` increments `token_version` and revokes active refresh sessions immediately (`404 USER_NOT_FOUND`, `422 INVALID_STORE` if referenced `store_id` missing).
- `GET /api/v1/admin/search-sync-jobs?status=&entity_type=&sort=created_at_desc|created_at_asc&dir=&limit=20&cursor=`:
  - `status`: `pending`, `running`, `completed`, `failed`; `entity_type`: `BRAND`, `CATEGORY`.
