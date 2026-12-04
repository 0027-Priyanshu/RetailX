CREATE EXTENSION IF NOT EXISTS citext;

CREATE TABLE stores (
    id              UUID PRIMARY KEY,
    code            VARCHAR(32) NOT NULL UNIQUE,
    name            VARCHAR(150) NOT NULL,
    phone           VARCHAR(20) NOT NULL,
    email           CITEXT NULL,
    address_line1   VARCHAR(200) NOT NULL,
    address_line2   VARCHAR(200) NULL,
    landmark        VARCHAR(150) NULL,
    locality        VARCHAR(120) NOT NULL,
    city            VARCHAR(100) NOT NULL,
    district        VARCHAR(100) NOT NULL,
    state           VARCHAR(100) NOT NULL,
    pincode         CHAR(6) NOT NULL,
    timezone        VARCHAR(64) NOT NULL DEFAULT 'Asia/Kolkata',
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_stores_pincode CHECK (pincode ~ '^[1-9][0-9]{5}$'),
    CONSTRAINT chk_stores_code_nonblank CHECK (btrim(code) <> '')
);
