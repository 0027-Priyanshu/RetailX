CREATE TABLE users (
    id              UUID PRIMARY KEY,
    email           CITEXT NOT NULL UNIQUE,
    full_name       VARCHAR(150) NOT NULL,
    password_hash   TEXT NOT NULL,
    role            VARCHAR(32) NOT NULL,
    store_id        UUID NULL REFERENCES stores(id) ON DELETE RESTRICT,
    token_version   BIGINT NOT NULL DEFAULT 1,
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_users_role CHECK (role IN ('ADMIN', 'STORE_MANAGER', 'STAFF', 'CUSTOMER')),
    CONSTRAINT chk_users_token_version CHECK (token_version >= 1),
    CONSTRAINT chk_users_global_roles_no_store CHECK (
        role IN ('STORE_MANAGER', 'STAFF') OR store_id IS NULL
    )
);

CREATE INDEX idx_users_store_id
    ON users (store_id)
    WHERE store_id IS NOT NULL;

CREATE TABLE refresh_token_sessions (
    id                  UUID PRIMARY KEY,
    user_id             UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    family_id           UUID NOT NULL,
    jti                 UUID NOT NULL UNIQUE,
    token_hash          CHAR(64) NOT NULL UNIQUE,
    expires_at          TIMESTAMPTZ NOT NULL,
    revoked_at          TIMESTAMPTZ NULL,
    revocation_reason   VARCHAR(64) NULL,
    replaced_by_jti     UUID NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_used_at        TIMESTAMPTZ NULL,
    CONSTRAINT chk_refresh_hash_hex CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_refresh_revocation_consistency CHECK (
        (revoked_at IS NULL AND revocation_reason IS NULL)
        OR (revoked_at IS NOT NULL AND revocation_reason IS NOT NULL)
    )
);

CREATE INDEX idx_refresh_user_family
    ON refresh_token_sessions (user_id, family_id);

CREATE INDEX idx_refresh_active_expires
    ON refresh_token_sessions (expires_at)
    WHERE revoked_at IS NULL;
