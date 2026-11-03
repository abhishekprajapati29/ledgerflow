-- Accounts hold a cached balance. The ledger_entries table is the source of truth;
-- the balance column is updated in the same transaction and can be rebuilt from it.
CREATE TABLE accounts (
    id            UUID        PRIMARY KEY,
    owner_ref     VARCHAR(64) NOT NULL,
    type          VARCHAR(16) NOT NULL CHECK (type IN ('CUSTOMER', 'SYSTEM')),
    currency      VARCHAR(3)     NOT NULL,
    balance_minor BIGINT      NOT NULL DEFAULT 0,
    status        VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    version       BIGINT      NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ NOT NULL,
    updated_at    TIMESTAMPTZ NOT NULL,
    -- Defence in depth: even if application code is wrong, a customer can never go negative.
    CONSTRAINT customer_balance_non_negative CHECK (type = 'SYSTEM' OR balance_minor >= 0)
);

-- One SYSTEM account per currency represents money entering or leaving the platform
-- (for example a card top-up). It is allowed to go negative.
CREATE UNIQUE INDEX ux_system_account_per_currency ON accounts (currency) WHERE type = 'SYSTEM';

CREATE TABLE transfers (
    id                     UUID        PRIMARY KEY,
    type                   VARCHAR(16) NOT NULL CHECK (type IN ('DEPOSIT', 'TRANSFER')),
    source_account_id      UUID        NOT NULL REFERENCES accounts (id),
    destination_account_id UUID        NOT NULL REFERENCES accounts (id),
    amount_minor           BIGINT      NOT NULL CHECK (amount_minor > 0),
    currency               VARCHAR(3)     NOT NULL,
    status                 VARCHAR(16) NOT NULL,
    idempotency_key        VARCHAR(128) NOT NULL,
    request_hash           VARCHAR(64)    NOT NULL,
    created_at             TIMESTAMPTZ NOT NULL,
    CONSTRAINT different_accounts CHECK (source_account_id <> destination_account_id),
    CONSTRAINT ux_transfers_idempotency_key UNIQUE (idempotency_key)
);

-- Double-entry ledger: every transfer writes exactly one DEBIT and one CREDIT of equal amount,
-- so SUM(credits) - SUM(debits) across the whole table is always zero.
CREATE TABLE ledger_entries (
    id                  BIGSERIAL   PRIMARY KEY,
    transfer_id         UUID        NOT NULL REFERENCES transfers (id),
    account_id          UUID        NOT NULL REFERENCES accounts (id),
    direction           VARCHAR(6)  NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount_minor        BIGINT      NOT NULL CHECK (amount_minor > 0),
    currency            VARCHAR(3)     NOT NULL,
    balance_after_minor BIGINT      NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_ledger_entries_account ON ledger_entries (account_id, id DESC);

-- Transactional outbox: events are written in the same transaction as the state change
-- and published to Kafka afterwards by OutboxRelay.
CREATE TABLE outbox_events (
    id             UUID         PRIMARY KEY,
    aggregate_type VARCHAR(32)  NOT NULL,
    aggregate_id   UUID         NOT NULL,
    event_type     VARCHAR(64)  NOT NULL,
    payload        JSONB        NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL,
    published_at   TIMESTAMPTZ,
    attempts       INT          NOT NULL DEFAULT 0,
    last_error     VARCHAR(512)
);
CREATE INDEX ix_outbox_unpublished ON outbox_events (created_at) WHERE published_at IS NULL;

INSERT INTO accounts (id, owner_ref, type, currency, status, created_at, updated_at) VALUES
    ('00000000-0000-0000-0000-000000000001', 'system:cash', 'SYSTEM', 'USD', 'ACTIVE', now(), now()),
    ('00000000-0000-0000-0000-000000000002', 'system:cash', 'SYSTEM', 'EUR', 'ACTIVE', now(), now()),
    ('00000000-0000-0000-0000-000000000003', 'system:cash', 'SYSTEM', 'GBP', 'ACTIVE', now(), now()),
    ('00000000-0000-0000-0000-000000000004', 'system:cash', 'SYSTEM', 'INR', 'ACTIVE', now(), now());
