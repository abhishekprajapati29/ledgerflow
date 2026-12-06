# LedgerFlow

[![CI](https://github.com/abhishekprajapati29/ledgerflow/actions/workflows/ci.yml/badge.svg)](https://github.com/abhishekprajapati29/ledgerflow/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 4.1](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F)
![React 19](https://img.shields.io/badge/React-19-61DAFB)
![License: MIT](https://img.shields.io/badge/License-MIT-blue)

A full-stack payments platform built around a double-entry ledger. Customers open accounts, deposit
and send money, and watch their statement update live. Operators reconcile the books, freeze accounts
and replay failed webhooks. Customers can also ask, in plain language, what happened on an account;
the answer cites the exact ledger entries, and every citation is checked against the database.

The point of the project is **correctness under failure and concurrency**, which is what payment systems
are judged on. Each guarantee is backed by a test that proves it:

| Guarantee | How | Proven by |
|---|---|---|
| A retried request never moves money twice | `Idempotency-Key` per user, enforced by a `UNIQUE` constraint in the same transaction ([ADR-0003](docs/adr/0003-idempotency-via-unique-constraint.md)) | 20 parallel requests with one key → exactly 1 transfer; 9,000+ retries during load tests → 0 double payments |
| A balance never goes negative | Row locks (`SELECT … FOR UPDATE`) plus a database `CHECK` constraint ([ADR-0002](docs/adr/0002-pessimistic-ordered-locking.md)) | 50 parallel 1.00 transfers from a 10.00 balance → exactly 10 succeed |
| Opposite transfers cannot deadlock | Locks are always taken in account-id order | 40 parallel A→B / B→A transfers → all succeed |
| Money is never created or destroyed | Double-entry ledger, plus a reconciliation job | Ledger invariants asserted after every integration test and after every load test |
| An event is never lost between the database and Kafka | Transactional outbox with a `FOR UPDATE SKIP LOCKED` relay ([ADR-0004](docs/adr/0004-transactional-outbox.md)) | Event consumed from a real broker in Testcontainers |
| A webhook is delivered once per endpoint, or parked for an operator | Idempotent consumer, exponential backoff, dead-letter topic, HMAC signatures, SSRF guard ([ADR-0006](docs/adr/0006-webhooks-retries-and-dead-letters.md)) | Failing receiver → retries → DLT → operator redelivery succeeds |
| Customers only ever see their own money | JWT + rotating refresh tokens with reuse detection; ownership checks that answer 404 ([ADR-0005](docs/adr/0005-authentication-and-authorization.md)) | 10 security tests, plus the browser walkthrough |
| The AI cannot invent transactions | Answers are built from entries retrieved by SQL, and citations are validated in code ([ADR-0007](docs/adr/0007-grounded-ai-explanations.md)) | Invented entry ids are stripped; an answer left ungrounded falls back to a computed one |

## Screenshots

| Account: balance, transfers, cited explanation, statement | Operations console |
|---|---|
| ![Account page](docs/screenshots/account.png) | ![Operations console](docs/screenshots/operations.png) |

| One trace from HTTP request through the outbox to the Kafka consumer | Grafana during the load tests |
|---|---|
| ![Jaeger trace](docs/screenshots/trace.png) | ![Grafana dashboard](docs/screenshots/grafana.png) |

## Architecture

```mermaid
flowchart LR
    browser([Browser<br/>React + TypeScript]) -->|HTTPS| nginx[nginx<br/>SPA + /api proxy]
    nginx -->|REST, SSE| api
    subgraph app [LedgerFlow API: Spring Boot modular monolith]
        api[Controllers] --> identity[identity]
        api --> transfer[transfer]
        api --> account[account]
        api --> ledger[ledger]
        api --> insight[insight]
        transfer --> account
        transfer --> ledger
        transfer --> outbox[outbox]
        relay[OutboxRelay<br/>SKIP LOCKED]
        notification[notification<br/>webhooks + live updates]
    end
    transfer -->|one transaction| db[(PostgreSQL)]
    relay -->|poll| db
    relay -->|at-least-once| kafka[[Kafka]]
    kafka --> notification
    notification -->|signed POST| hooks([Customer webhooks])
    notification -->|SSE| nginx
    api -->|rate limits| redis[(Redis)]
    insight -->|optional| llm([Ollama / OpenAI-compatible])
    app -.->|metrics| prom[Prometheus → Grafana]
    app -.->|OTLP traces| jaeger[Jaeger]
```

### One transfer, end to end

```mermaid
sequenceDiagram
    participant C as Client
    participant S as TransferService
    participant DB as PostgreSQL
    participant R as OutboxRelay
    participant K as Kafka
    participant W as Webhooks / live updates
    C->>S: POST /transfers (Idempotency-Key: k1)
    S->>DB: has this user used k1?
    alt yes, same body
        S-->>C: 200 original transfer (Idempotent-Replayed: true)
    else new
        S->>DB: BEGIN
        S->>DB: lock both accounts in id order (FOR UPDATE)
        S->>DB: update balances, insert transfer + 2 ledger entries + outbox row (with traceparent)
        S->>DB: COMMIT
        S-->>C: 201 Created
    end
    R->>DB: claim unpublished rows (FOR UPDATE SKIP LOCKED)
    R->>K: publish the batch, continuing each request's trace
    R->>DB: mark published
    K->>W: consume (de-duplicated on eventId)
    W-->>C: signed webhook, SSE update in the open browser
```

Money is stored as whole minor units (`BIGINT` cents or paise), never floating point. The API and the
UI pass amounts as decimal strings, so floating-point rounding never reaches the ledger.

## Run it

Prerequisites: Docker. For development without containers: Java 21 and Node 22.

```bash
docker compose --profile app up -d --build
```

| What | Where |
|---|---|
| Web app | http://localhost:3000. Register a customer, or sign in as the operator `ops` / `ops-password-change-me` |
| API docs (Swagger UI) | http://localhost:8080/swagger-ui.html |
| Grafana dashboard | http://localhost:3001 |
| Jaeger traces | http://localhost:16686 |
| Prometheus and alert rules | http://localhost:9090 |

The AI explanation works without any model: by default it is computed from the ledger by rules. To
use an LLM, set `AI_PROVIDER=ollama` (with Ollama running on the host) or `AI_PROVIDER=openai` plus
`OPENAI_API_KEY` (any OpenAI-compatible API via `OPENAI_BASE_URL`), and `AI_MODEL`.

### Development

```bash
docker compose up -d                       # Postgres, Kafka, Redis
cd backend && ./mvnw spring-boot:run       # API on :8080
cd frontend && npm install && npm run dev  # UI on :5173, proxies /api to :8080
```

### Try the API

```bash
TOKEN=$(curl -s -XPOST localhost:8080/api/v1/auth/register -H 'Content-Type: application/json' \
          -d '{"username":"alice","password":"correct-horse-battery"}' | jq -r .accessToken)
AUTH="Authorization: Bearer $TOKEN"
A=$(curl -s -XPOST localhost:8080/api/v1/accounts -H "$AUTH" -H 'Content-Type: application/json' \
      -d '{"currency":"INR"}' | jq -r .id)

curl -XPOST localhost:8080/api/v1/accounts/$A/deposits -H "$AUTH" -H 'Content-Type: application/json' \
     -H 'Idempotency-Key: dep-1' -d '{"amount":"1000.00","currency":"INR"}'

# Run this twice: the second call returns the same transfer with Idempotent-Replayed: true.
curl -i -XPOST localhost:8080/api/v1/transfers -H "$AUTH" -H 'Content-Type: application/json' \
     -H 'Idempotency-Key: tx-1' \
     -d "{\"sourceAccountId\":\"$A\",\"destinationAccountId\":\"<another account id>\",\"amount\":\"250.50\",\"currency\":\"INR\"}"

curl -XPOST localhost:8080/api/v1/accounts/$A/explain -H "$AUTH" -H 'Content-Type: application/json' \
     -d '{"question":"Where did my money go?","days":30}'
```

Errors are [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem details with a stable `code`
(`insufficient_funds`, `idempotency_key_reused`, `account_not_active`, `rate_limited`, …).

## API

| Method | Path | Who | Notes |
|---|---|---|---|
| `POST` | `/api/v1/auth/register`, `/login`, `/refresh`, `/logout` | anyone | Access token in the body; refresh token in an HttpOnly cookie, rotated on every use |
| `GET` | `/api/v1/me` | signed in | |
| `POST` / `GET` | `/api/v1/accounts` | customer / operator | Customers see their own accounts; operators see all |
| `GET` | `/api/v1/accounts/{id}` | owner, operator | Someone else's account answers `404`, not `403` |
| `POST` | `/api/v1/accounts/{id}/deposits` | owner | Requires `Idempotency-Key` |
| `GET` | `/api/v1/accounts/{id}/entries?before=&limit=` | owner, operator | Keyset pagination |
| `POST` | `/api/v1/accounts/{id}/explain` | owner, operator | `{question, days}` → answer + verified citations |
| `POST` | `/api/v1/transfers` | customer | Requires `Idempotency-Key`. `201` executed, `200` replayed. Operators cannot move money |
| `GET` | `/api/v1/transfers/{id}` | participant, operator | |
| `GET` | `/api/v1/stream` | signed in | Server-sent events: your accounts, or everything for operators |
| `POST` / `GET` / `DELETE` | `/api/v1/webhooks`, `/{id}/deliveries` | customer | The signing secret is returned once, at creation |
| `POST` | `/api/v1/ops/accounts/{id}/freeze`, `/unfreeze` | operator | Reason required, audited |
| `POST` / `GET` | `/api/v1/ops/reconciliation/runs` | operator | Also runs nightly |
| `GET` / `POST` | `/api/v1/ops/webhook-deliveries/failed`, `/{id}/redeliver` | operator | Dead-letter handling |
| `GET` | `/api/v1/ops/audit` | operator | |

Kafka topics: `ledgerflow.account.events` and `ledgerflow.transfer.events` (keyed by aggregate id, with
`eventId`, `eventType` and `traceparent` headers), and `ledgerflow.transfer.events.DLT`.

## Tests

```bash
cd backend && ./mvnw verify      # 58 tests on real Postgres, Kafka and Redis (Testcontainers), plus ArchUnit rules
cd frontend && npm test          # 23 unit and component tests (Vitest, Testing Library)
cd frontend && npm run e2e       # browser walkthrough against a running stack (Playwright)
```

| Suite | What it covers |
|---|---|
| `TransferIntegrationTest` | Happy path and every rejection path over real HTTP |
| `ConcurrencyIntegrationTest` | Overdraw race, deadlock avoidance, idempotency under a retry storm |
| `SecurityIntegrationTest` | Tokens, refresh rotation and reuse detection, ownership, roles, per-user idempotency keys |
| `ReliabilityIntegrationTest` | Webhook signing, retries, dead letters and redelivery; reconciliation; rate limits; live SSE |
| `OutboxIntegrationTest` | Events reach a real broker with their headers, and the request's trace context travels with them |
| `InsightServiceTest`, `InsightIntegrationTest` | Invented citations are stripped; ungrounded or failing LLM answers fall back to rules |
| `ArchitectureTest` | No cycles between modules; only messaging modules touch Kafka; controllers never use repositories |
| Frontend | Money formatting and validation, SSE parsing, one shared token refresh, idempotency key reused on retry, citation rendering |
| `e2e/walkthrough.mjs` | Register, deposit, transfer, live update in a second browser, overdraw rejected, cited explanation, another user gets 404, operator console |

Integration tests also assert the ledger invariants after every test, so a test that breaks
double-entry accounting fails even if it was written for something else.

## Performance

On a single 4 vCPU machine running the whole stack and the load generator, 200 transfers/s plus 50/s
into one hot account plus 100 reads/s gave **p50 6.6 ms, p95 20.6 ms and p99 48.7 ms with zero
errors**. The machine saturates at about 700 requests/s, where the service gets slower but never wrong:
no errors, no double payments, and a balanced ledger. Method, every run, and the bottleneck the load
test found and fixed: [PERFORMANCE.md](docs/PERFORMANCE.md).

## Tech stack

**Backend:** Java 21 (virtual threads) · Spring Boot 4.1 · Spring Security (OAuth2 resource server, JWT) ·
Spring Data JPA / Hibernate 7 · PostgreSQL 17 · Flyway · Apache Kafka 3.9 · Redis · Resilience4j ·
Spring AI 2.0 · springdoc-openapi

**Frontend:** React 19 · TypeScript (strict) · Vite · TanStack Query · React Router · Vitest · Playwright

**Operations:** Docker · nginx · Micrometer · Prometheus · Grafana · OpenTelemetry · Jaeger · k6 ·
Testcontainers · ArchUnit · GitHub Actions

## Design decisions

- [ADR-0001: Modular monolith first](docs/adr/0001-modular-monolith.md)
- [ADR-0002: Pessimistic row locks taken in id order](docs/adr/0002-pessimistic-ordered-locking.md)
- [ADR-0003: Idempotency through a unique constraint](docs/adr/0003-idempotency-via-unique-constraint.md)
- [ADR-0004: Transactional outbox for Kafka events](docs/adr/0004-transactional-outbox.md)
- [ADR-0005: Authentication and authorization](docs/adr/0005-authentication-and-authorization.md)
- [ADR-0006: Webhook delivery, retries and dead letters](docs/adr/0006-webhooks-retries-and-dead-letters.md)
- [ADR-0007: Grounded AI explanations](docs/adr/0007-grounded-ai-explanations.md)
- [ADR-0008: Observability: metrics, traces and alerts](docs/adr/0008-observability.md)

## Roadmap

See [ROADMAP.md](docs/ROADMAP.md).

## License

[MIT](LICENSE)
