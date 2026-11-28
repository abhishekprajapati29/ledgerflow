CREATE TABLE webhook_endpoints (
    id         UUID         PRIMARY KEY,
    owner_ref  VARCHAR(64)  NOT NULL,
    url        VARCHAR(512) NOT NULL,
    secret     VARCHAR(64)  NOT NULL,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_webhook_endpoints_owner ON webhook_endpoints (owner_ref) WHERE active;

-- One row per (event, endpoint). The unique key makes the Kafka consumer idempotent: a redelivered
-- event never calls an endpoint that already received it.
CREATE TABLE webhook_deliveries (
    id            UUID         PRIMARY KEY,
    event_id      UUID         NOT NULL,
    event_type    VARCHAR(64)  NOT NULL,
    endpoint_id   UUID         NOT NULL REFERENCES webhook_endpoints (id),
    payload       JSONB        NOT NULL,
    status        VARCHAR(16)  NOT NULL CHECK (status IN ('PENDING', 'DELIVERED', 'FAILED', 'DEAD')),
    attempts      INT          NOT NULL DEFAULT 0,
    response_code INT,
    last_error    VARCHAR(512),
    created_at    TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ux_webhook_delivery UNIQUE (event_id, endpoint_id)
);
CREATE INDEX ix_webhook_deliveries_endpoint ON webhook_deliveries (endpoint_id, created_at DESC);
CREATE INDEX ix_webhook_deliveries_dead ON webhook_deliveries (status) WHERE status IN ('FAILED', 'DEAD');

CREATE TABLE reconciliation_runs (
    id                UUID        PRIMARY KEY,
    started_at        TIMESTAMPTZ NOT NULL,
    finished_at       TIMESTAMPTZ NOT NULL,
    triggered_by      VARCHAR(64) NOT NULL,
    accounts_checked  BIGINT      NOT NULL,
    mismatched        BIGINT      NOT NULL,
    imbalance_minor   BIGINT      NOT NULL,
    status            VARCHAR(16) NOT NULL CHECK (status IN ('OK', 'MISMATCH')),
    details           JSONB
);
CREATE INDEX ix_reconciliation_runs_started ON reconciliation_runs (started_at DESC);
