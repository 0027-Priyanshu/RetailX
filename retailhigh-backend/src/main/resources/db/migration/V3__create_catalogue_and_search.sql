CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE categories (
    id              UUID PRIMARY KEY,
    name            VARCHAR(120) NOT NULL,
    slug            VARCHAR(140) NOT NULL UNIQUE,
    parent_id       UUID NULL REFERENCES categories(id) ON DELETE RESTRICT,
    description     TEXT NULL,
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_categories_not_self_parent CHECK (parent_id IS NULL OR parent_id <> id),
    CONSTRAINT chk_categories_name_nonblank CHECK (btrim(name) <> ''),
    CONSTRAINT chk_categories_slug_nonblank CHECK (btrim(slug) <> '')
);

CREATE TABLE brands (
    id              UUID PRIMARY KEY,
    name            VARCHAR(120) NOT NULL UNIQUE,
    slug            VARCHAR(140) NOT NULL UNIQUE,
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_brands_name_nonblank CHECK (btrim(name) <> ''),
    CONSTRAINT chk_brands_slug_nonblank CHECK (btrim(slug) <> '')
);

CREATE TABLE products (
    id                  UUID PRIMARY KEY,
    sku                 VARCHAR(64) NOT NULL UNIQUE,
    barcode             VARCHAR(64) NULL UNIQUE,
    name                VARCHAR(255) NOT NULL,
    description         TEXT NULL,
    brand_id            UUID NOT NULL REFERENCES brands(id) ON DELETE RESTRICT,
    category_id         UUID NOT NULL REFERENCES categories(id) ON DELETE RESTRICT,
    mrp_paise           INTEGER NOT NULL,
    selling_price_paise INTEGER NOT NULL,
    gst_bps             SMALLINT NOT NULL DEFAULT 0,
    unit_label          VARCHAR(40) NOT NULL,
    pack_size           NUMERIC(10,3) NULL,
    is_active           BOOLEAN NOT NULL DEFAULT TRUE,
    search_vector       TSVECTOR NOT NULL DEFAULT ''::tsvector,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_products_sku_nonblank CHECK (btrim(sku) <> ''),
    CONSTRAINT chk_products_name_nonblank CHECK (btrim(name) <> ''),
    CONSTRAINT chk_products_unit_nonblank CHECK (btrim(unit_label) <> ''),
    CONSTRAINT chk_products_mrp_positive CHECK (mrp_paise > 0),
    CONSTRAINT chk_products_selling_positive CHECK (selling_price_paise > 0),
    CONSTRAINT chk_products_selling_lte_mrp CHECK (selling_price_paise <= mrp_paise),
    CONSTRAINT chk_products_gst_bps CHECK (gst_bps >= 0 AND gst_bps <= 2800),
    CONSTRAINT chk_products_pack_size CHECK (pack_size IS NULL OR pack_size > 0)
);

CREATE INDEX idx_categories_parent
    ON categories (parent_id)
    WHERE parent_id IS NOT NULL;

CREATE INDEX idx_products_search_vector_gin
    ON products USING GIN (search_vector) WITH (fastupdate = off);

CREATE INDEX idx_products_name_trgm_gin
    ON products USING GIN (name gin_trgm_ops) WITH (fastupdate = off);

CREATE INDEX idx_products_active_cat_brand_price
    ON products (category_id, brand_id, selling_price_paise, id)
    WHERE is_active = TRUE;

CREATE INDEX idx_products_active_brand_price
    ON products (brand_id, selling_price_paise, id)
    WHERE is_active = TRUE;

CREATE INDEX idx_products_active_price_id
    ON products (selling_price_paise, id)
    WHERE is_active = TRUE;

CREATE INDEX idx_products_active_name_id
    ON products (name, id)
    WHERE is_active = TRUE;

CREATE INDEX idx_products_active_created_id_desc
    ON products (created_at DESC, id DESC)
    WHERE is_active = TRUE;

CREATE OR REPLACE FUNCTION trg_products_search_vector()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    v_brand_name    VARCHAR(120);
    v_category_name VARCHAR(120);
BEGIN
    IF current_setting('retailhigh.defer_search_sync', true) = 'on' THEN
        RETURN NEW;
    END IF;

    SELECT b.name INTO v_brand_name FROM brands b WHERE b.id = NEW.brand_id;
    SELECT c.name INTO v_category_name FROM categories c WHERE c.id = NEW.category_id;

    NEW.search_vector :=
        setweight(to_tsvector('simple', coalesce(NEW.name, '')), 'A') ||
        setweight(to_tsvector('simple', coalesce(v_brand_name, '') || ' ' || coalesce(v_category_name, '')), 'B') ||
        setweight(to_tsvector('simple', coalesce(NEW.unit_label, '') || ' ' || coalesce(NEW.description, '')), 'C');

    RETURN NEW;
END;
$$;

CREATE TRIGGER products_search_vector_trg
    BEFORE INSERT OR UPDATE ON products
    FOR EACH ROW
    EXECUTE FUNCTION trg_products_search_vector();
