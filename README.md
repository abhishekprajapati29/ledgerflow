# LedgerFlow

[![CI](https://github.com/abhishekprajapati29/ledgerflow/actions/workflows/ci.yml/badge.svg)](https://github.com/abhishekprajapati29/ledgerflow/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 4.1](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F)
![License: MIT](https://img.shields.io/badge/License-MIT-blue)

A payments and double-entry ledger service. Customers hold accounts in one currency, deposit money,
and transfer it to each other. Every movement is recorded twice in an append-only ledger and
published to Kafka.

The point of the project is **correctness under failure and concurrency**, the problems that
real payment systems are judged on, each backed by a test that proves it:

| Guarantee | How | Proven by |
|---|---|---|
| A retried request never moves money twice | `Idempotency-Key` header, enforced by a `UNIQUE` constraint in the same transaction ([ADR-0003](docs/adr/0003-idempotency-via-unique-constraint.md)) | 20 parallel requests with one key → exactly 1 transfer |
| A customer balance never goes negative | Row locks (`SELECT … FOR UPDATE`) plus a database `CHECK` constraint ([ADR-0002](docs/adr/0002-pessimistic-ordered-locking.md)) | 50 parallel 1.00 transfers from a 10.00 balance → exactly 10 succeed |
| Opposite transfers cannot deadlock | Locks are always taken in account-id order | 40 parallel A→B / B→A transfers → all succeed |
| Money is never created or destroyed | Double-entry ledger: one DEBIT and one CREDIT per transfer | After every test: Σ credits − Σ debits = 0, and every cached balance equals its ledger sum |
| An event is never lost between the DB and Kafka | Transactional outbox with a `FOR UPDATE SKIP LOCKED` relay ([ADR-0004](docs/adr/0004-transactional-outbox.md)) | Testcontainers test consumes the event from a real broker |
| Module boundaries stay clean | Modular monolith ([ADR-0001](docs/adr/0001-modular-monolith.md)) | ArchUnit rules fail the build on violations |

## Architecture

```mermaid
flowchart LR
    client([Client]) -->|REST + Idempotency-Key| api[Spring MVC controllers]
    subgraph app [LedgerFlow - modular monolith]
        api --> transfer[transfer]
        api --> account[account]
        api --> ledger[ledger]
        transfer --> account
        transfer --> ledger
        transfer --> outbox[outbox]
        account --> outbox
        relay[OutboxRelay<br/>scheduled, SKIP LOCKED]
    end
    transfer -->|one transaction| db[(PostgreSQL)]
    relay -->|poll unpublished| db
    relay -->|at-least-once| kafka[[Kafka]]
```

### What happens in one transfer

```mermaid
sequenceDiagram
    participant C as Client
    participant S as TransferService
    participant DB as PostgreSQL
    participant R as OutboxRelay
    participant K as Kafka
    C->>S: POST /transfers (Idempotency-Key: k1)
    S->>DB: key k1 seen before?
    alt seen, same body
        S-->>C: 200 original transfer (Idempotent-Replayed: true)
    else new
        S->>DB: BEGIN
        S->>DB: lock both accounts in id order (FOR UPDATE)
        S->>DB: update balances, insert transfer + 2 ledger entries + outbox row
        S->>DB: COMMIT
        S-->>C: 201 Created
    end
    R->>DB: claim unpublished rows (FOR UPDATE SKIP LOCKED)
    R->>K: publish (key = transfer id)
    R->>DB: mark published
```

### Data model

```mermaid
erDiagram
    accounts ||--o{ ledger_entries : has
    transfers ||--|{ ledger_entries : "creates 2"
    accounts {
        uuid id PK
        varchar type "CUSTOMER | SYSTEM"
        varchar currency
        bigint balance_minor "cached, CHECK >= 0 for CUSTOMER"
        bigint version
    }
    transfers {
        uuid id PK
        varchar idempotency_key UK
        varchar request_hash "SHA-256 of the request"
        bigint amount_minor
    }
    ledger_entries {
        bigserial id PK
        varchar direction "DEBIT | CREDIT"
        bigint amount_minor
        bigint balance_after_minor
    }
    outbox_events {
        uuid id PK
        jsonb payload
        timestamptz published_at "NULL until sent"
    }
```

Money is stored as a whole number of minor units (`BIGINT` cents or paise), never floating point.
The API accepts decimal amounts and rejects any amount with more decimal places than the currency
allows (`1.001 USD` → `400 invalid_amount`).

## Run it

Prerequisites: Java 21 and Docker.

```bash
docker compose up -d          # Postgres 17 + Kafka 3.9 (KRaft)
cd backend && ./mvnw spring-boot:run
```

Or run everything in containers:

```bash
docker compose --profile app up -d --build
```

- API docs (Swagger UI): http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health
- Metrics: http://localhost:8080/actuator/prometheus

### Try it

```bash
# Open two accounts
A=$(curl -s -XPOST localhost:8080/api/v1/accounts -H 'Content-Type: application/json' \
      -d '{"ownerRef":"alice","currency":"INR"}' | jq -r .id)
B=$(curl -s -XPOST localhost:8080/api/v1/accounts -H 'Content-Type: application/json' \
      -d '{"ownerRef":"bob","currency":"INR"}' | jq -r .id)

# Deposit, then transfer. Run the transfer twice: the second call replays, it does not pay twice.
curl -XPOST localhost:8080/api/v1/accounts/$A/deposits -H 'Content-Type: application/json' \
     -H 'Idempotency-Key: dep-1' -d '{"amount":"1000.00","currency":"INR"}'
curl -i -XPOST localhost:8080/api/v1/transfers -H 'Content-Type: application/json' \
     -H 'Idempotency-Key: tx-1' \
     -d "{\"sourceAccountId\":\"$A\",\"destinationAccountId\":\"$B\",\"amount\":\"250.50\",\"currency\":\"INR\"}"

# Statement (cursor-paginated)
curl "localhost:8080/api/v1/accounts/$A/entries?limit=20"
```

Errors use [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem details with a stable `code`:

```json
{
  "type": "https://ledgerflow.dev/problems/insufficient_funds",
  "title": "Unprocessable Content",
  "status": 422,
  "detail": "account 01a2408a-… has insufficient funds",
  "code": "insufficient_funds"
}
```

## API

| Method | Path | Notes |
|---|---|---|
| `POST` | `/api/v1/accounts` | Open a customer account |
| `GET` | `/api/v1/accounts/{id}` | Account with current balance |
| `GET` | `/api/v1/accounts?ownerRef=` | List customer accounts |
| `POST` | `/api/v1/accounts/{id}/deposits` | Requires `Idempotency-Key` |
| `POST` | `/api/v1/transfers` | Requires `Idempotency-Key`. `201` when executed, `200` + `Idempotent-Replayed: true` on retry |
| `GET` | `/api/v1/transfers/{id}` | |
| `GET` | `/api/v1/accounts/{id}/entries?before=&limit=` | Keyset pagination: pass `nextCursor` as `before` |

Kafka topics: `ledgerflow.account.events` and `ledgerflow.transfer.events`, keyed by aggregate id so
events for one account or transfer stay in order. Headers carry `eventId` (for consumer
de-duplication) and `eventType`.

## Tests

```bash
cd backend && ./mvnw verify   # unit + integration tests; needs Docker for Testcontainers
```

| Suite | What it covers |
|---|---|
| `MoneyTest` | Decimal ↔ minor-unit conversion, precision and overflow rules |
| `TransferIntegrationTest` | Happy path and every rejection path over real HTTP |
| `ConcurrencyIntegrationTest` | Overdraw race, deadlock avoidance, idempotency under a retry storm |
| `OutboxIntegrationTest` | Event reaches a real Kafka broker with the right headers |
| `ArchitectureTest` | No cycles between modules; only `outbox` touches Kafka; controllers never use repositories |

Integration tests also assert the ledger invariants after every test, so any test that breaks
double-entry accounting fails, not only the ones written for it.

## Tech stack

Java 21 (virtual threads) · Spring Boot 4.1 · Spring Data JPA / Hibernate 7 · PostgreSQL 17 ·
Flyway · Apache Kafka 3.9 · Micrometer + Prometheus · springdoc-openapi · JUnit 5 · Testcontainers 2 ·
ArchUnit · Docker · GitHub Actions

## Design decisions

- [ADR-0001: Modular monolith first](docs/adr/0001-modular-monolith.md)
- [ADR-0002: Pessimistic row locks taken in id order](docs/adr/0002-pessimistic-ordered-locking.md)
- [ADR-0003: Idempotency through a unique constraint](docs/adr/0003-idempotency-via-unique-constraint.md)
- [ADR-0004: Transactional outbox for Kafka events](docs/adr/0004-transactional-outbox.md)
- [ADR-0005: Authentication and authorization](docs/adr/0005-authentication-and-authorization.md)
- [ADR-0006: Webhook delivery, retries and dead letters](docs/adr/0006-webhooks-retries-and-dead-letters.md)
- [ADR-0007: Grounded AI explanations](docs/adr/0007-grounded-ai-explanations.md)

## Roadmap

See [ROADMAP.md](docs/ROADMAP.md). Next up: authentication and per-customer access control, then the React dashboard.
