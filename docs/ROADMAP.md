# Roadmap

| # | Milestone | Status |
|---|---|---|
| 1 | **Core ledger**: accounts, deposits, transfers, idempotency, double-entry ledger, statement, outbox → Kafka, problem-details errors, OpenAPI, Testcontainers tests, ArchUnit, Docker, CI | ✅ Done |
| 2 | **Security**: JWT access tokens, rotating refresh tokens with reuse detection, roles (CUSTOMER, OPERATOR), ownership checks, per-user idempotency keys, account freeze, audit log | ✅ Done |
| 3 | **React dashboard**: Vite + TypeScript + TanStack Query + React Router. Login, accounts, transfer form, live ledger, operator view, live updates, cited explanations. Amounts as strings end to end. Vitest + Playwright walkthrough | ✅ Done |
| 4 | **Reliability**: signed webhooks from an idempotent Kafka consumer with retries, dead-letter topic and operator redelivery; SSRF protection; circuit breakers; reconciliation job with advisory lock; Redis rate limiting; live updates over SSE; outbox retention | ✅ Done |
| 5 | **AI "explain this account"**: Spring AI 2.0 (Ollama or any OpenAI-compatible API), SQL retrieval of the account's entries, citations validated in code, invented citations rejected, timeout + circuit breaker, deterministic rule-based fallback | ✅ Done |
| 6 | **Production polish**: OpenTelemetry tracing through the outbox into Kafka, Prometheus alert rules, provisioned Grafana dashboard, k6 load test with [published numbers](PERFORMANCE.md), graceful shutdown with open SSE streams | ✅ Done |
| 7 | **Next**: public demo deployment, demo video, multi-instance load test, contract tests for the event schema | Planned |
