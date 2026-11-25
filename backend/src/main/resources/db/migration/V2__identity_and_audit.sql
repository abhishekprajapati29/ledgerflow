CREATE TABLE users (
    id            UUID         PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(16)  NOT NULL CHECK (role IN ('CUSTOMER', 'OPERATOR')),
    created_at    TIMESTAMPTZ  NOT NULL
);

-- Refresh tokens are stored hashed: a database leak must not let anyone mint sessions.
-- Rotation: each refresh revokes the old token and records its replacement. Presenting a token
-- that was already rotated means it was stolen, so the whole session family is revoked.
CREATE TABLE refresh_tokens (
    id          UUID        PRIMARY KEY,
    user_id     UUID        NOT NULL REFERENCES users (id),
    token_hash  VARCHAR(64) NOT NULL UNIQUE,
    expires_at  TIMESTAMPTZ NOT NULL,
    revoked_at  TIMESTAMPTZ,
    replaced_by UUID,
    created_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_refresh_tokens_user ON refresh_tokens (user_id);

-- Append-only record of who did what. Written in the same transaction as the action it describes.
CREATE TABLE audit_events (
    id          BIGSERIAL    PRIMARY KEY,
    actor       VARCHAR(64)  NOT NULL,
    action      VARCHAR(64)  NOT NULL,
    target_type VARCHAR(32),
    target_id   VARCHAR(64),
    details     JSONB,
    created_at  TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_audit_events_created ON audit_events (id DESC);
CREATE INDEX ix_audit_events_target ON audit_events (target_type, target_id);

-- Idempotency keys are scoped to the user who sent them. With a global unique key, user B could
-- send user A's key and receive A's transfer back as a "replay".
ALTER TABLE transfers ADD COLUMN initiated_by VARCHAR(64) NOT NULL DEFAULT 'system';
ALTER TABLE transfers ALTER COLUMN initiated_by DROP DEFAULT;
ALTER TABLE transfers DROP CONSTRAINT ux_transfers_idempotency_key;
ALTER TABLE transfers ADD CONSTRAINT ux_transfers_idempotency_key UNIQUE (initiated_by, idempotency_key);

CREATE INDEX ix_accounts_owner ON accounts (owner_ref);
CREATE INDEX ix_transfers_source ON transfers (source_account_id);
CREATE INDEX ix_transfers_destination ON transfers (destination_account_id);
