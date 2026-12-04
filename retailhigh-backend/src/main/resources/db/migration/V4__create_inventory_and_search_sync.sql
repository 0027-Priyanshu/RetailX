CREATE TABLE inventory (
    id                  UUID PRIMARY KEY,
    store_id            UUID NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    product_id          UUID NOT NULL REFERENCES products(id) ON DELETE RESTRICT,
    quantity_on_hand    INTEGER NOT NULL DEFAULT 0,
    reserved_quantity   INTEGER NOT NULL DEFAULT 0,
    available_quantity  INTEGER GENERATED ALWAYS AS (quantity_on_hand - reserved_quantity) STORED,
    reorder_threshold   INTEGER NOT NULL DEFAULT 10,
    expiry_date         DATE NULL,
    aisle_location      VARCHAR(64) NULL,
    version             BIGINT NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_inventory_store_product UNIQUE (store_id, product_id),
    CONSTRAINT chk_inventory_qty_nonneg CHECK (quantity_on_hand >= 0),
    CONSTRAINT chk_inventory_reserved_nonneg CHECK (reserved_quantity >= 0),
    CONSTRAINT chk_inventory_reserved_lte_qty CHECK (reserved_quantity <= quantity_on_hand),
    CONSTRAINT chk_inventory_reorder_nonneg CHECK (reorder_threshold >= 0)
);

CREATE INDEX idx_inventory_store_avail_product
    ON inventory (store_id, product_id)
    INCLUDE (available_quantity, quantity_on_hand, reserved_quantity, expiry_date)
    WHERE available_quantity > 0;

CREATE INDEX idx_inventory_store_expiry
    ON inventory (store_id, expiry_date ASC NULLS LAST, product_id)
    WHERE available_quantity > 0;

CREATE INDEX idx_inventory_product_id
    ON inventory (product_id);

CREATE INDEX idx_inventory_store_id_id
    ON inventory (store_id, id);

CREATE INDEX idx_inventory_store_expiry_id
    ON inventory (store_id, expiry_date ASC NULLS LAST, id);

CREATE INDEX idx_inventory_store_avail_id
    ON inventory (store_id, available_quantity ASC, id);

CREATE TABLE search_sync_jobs (
    id                          UUID PRIMARY KEY,
    entity_type                 VARCHAR(32) NOT NULL,
    entity_id                   UUID NOT NULL,
    status                      VARCHAR(24) NOT NULL DEFAULT 'pending',
    attempts                    INTEGER NOT NULL DEFAULT 0,
    max_attempts                INTEGER NOT NULL DEFAULT 5,
    last_processed_product_id   UUID NULL,
    total_processed             INTEGER NOT NULL DEFAULT 0,
    lease_owner                 VARCHAR(128) NULL,
    lease_expires_at            TIMESTAMPTZ NULL,
    next_retry_at               TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_error                  TEXT NULL,
    created_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at                TIMESTAMPTZ NULL,
    CONSTRAINT chk_sync_entity_type CHECK (entity_type IN ('BRAND', 'CATEGORY')),
    CONSTRAINT chk_sync_status CHECK (status IN ('pending', 'running', 'completed', 'failed')),
    CONSTRAINT chk_sync_attempts CHECK (attempts >= 0 AND max_attempts >= 1),
    CONSTRAINT chk_sync_total_processed CHECK (total_processed >= 0),
    CONSTRAINT chk_sync_running_lease CHECK (
        status <> 'running' OR (lease_owner IS NOT NULL AND lease_expires_at IS NOT NULL)
    )
);

CREATE INDEX idx_sync_jobs_claimable
    ON search_sync_jobs (next_retry_at ASC, created_at ASC)
    WHERE status = 'pending';

CREATE INDEX idx_sync_jobs_running_lease
    ON search_sync_jobs (lease_expires_at ASC)
    WHERE status = 'running';

CREATE INDEX idx_sync_jobs_created_id
    ON search_sync_jobs (created_at DESC, id DESC);

CREATE UNIQUE INDEX uq_sync_jobs_pending_entity
    ON search_sync_jobs (entity_type, entity_id)
    WHERE status = 'pending';

CREATE UNIQUE INDEX uq_sync_jobs_running_entity
    ON search_sync_jobs (entity_type, entity_id)
    WHERE status = 'running';

CREATE OR REPLACE FUNCTION retailhigh_uuid_v7()
RETURNS UUID
LANGUAGE plpgsql
AS $$
DECLARE
    v_time_ms BIGINT;
    v_rand    BYTEA;
    v_bytes   BYTEA;
BEGIN
    v_time_ms := floor(extract(epoch FROM clock_timestamp()) * 1000)::bigint;
    v_rand := decode(replace(gen_random_uuid()::text, '-', ''), 'hex');
    v_bytes := set_byte(v_rand, 0, ((v_time_ms >> 40) & 255)::int);
    v_bytes := set_byte(v_bytes, 1, ((v_time_ms >> 32) & 255)::int);
    v_bytes := set_byte(v_bytes, 2, ((v_time_ms >> 24) & 255)::int);
    v_bytes := set_byte(v_bytes, 3, ((v_time_ms >> 16) & 255)::int);
    v_bytes := set_byte(v_bytes, 4, ((v_time_ms >> 8) & 255)::int);
    v_bytes := set_byte(v_bytes, 5, (v_time_ms & 255)::int);
    v_bytes := set_byte(v_bytes, 6, (get_byte(v_bytes, 6) & 15) | 112);
    v_bytes := set_byte(v_bytes, 8, (get_byte(v_bytes, 8) & 63) | 128);
    RETURN encode(v_bytes, 'hex')::uuid;
END;
$$;

CREATE OR REPLACE FUNCTION trg_enqueue_brand_search_sync()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.name IS DISTINCT FROM OLD.name THEN
        INSERT INTO search_sync_jobs (
            id, entity_type, entity_id, status, next_retry_at, created_at, updated_at
        )
        VALUES (
            retailhigh_uuid_v7(), 'BRAND', NEW.id, 'pending', clock_timestamp(), clock_timestamp(), clock_timestamp()
        )
        ON CONFLICT (entity_type, entity_id) WHERE status = 'pending'
        DO UPDATE SET
            updated_at = clock_timestamp(),
            next_retry_at = clock_timestamp();
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER brands_name_search_sync_trg
    AFTER UPDATE OF name ON brands
    FOR EACH ROW
    EXECUTE FUNCTION trg_enqueue_brand_search_sync();

CREATE OR REPLACE FUNCTION trg_enqueue_category_search_sync()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.name IS DISTINCT FROM OLD.name THEN
        INSERT INTO search_sync_jobs (
            id, entity_type, entity_id, status, next_retry_at, created_at, updated_at
        )
        VALUES (
            retailhigh_uuid_v7(), 'CATEGORY', NEW.id, 'pending', clock_timestamp(), clock_timestamp(), clock_timestamp()
        )
        ON CONFLICT (entity_type, entity_id) WHERE status = 'pending'
        DO UPDATE SET
            updated_at = clock_timestamp(),
            next_retry_at = clock_timestamp();
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER categories_name_search_sync_trg
    AFTER UPDATE OF name ON categories
    FOR EACH ROW
    EXECUTE FUNCTION trg_enqueue_category_search_sync();
