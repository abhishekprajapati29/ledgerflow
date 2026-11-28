# ADR-0006: Webhook delivery, retries and dead letters

**Status:** Accepted

## Context
Customers register HTTPS endpoints to be told when money moves. Their endpoints will be slow, down,
or wrong, and none of that may affect payments or other customers.

## Decision
- **Asynchronous:** a Kafka consumer (`ledgerflow-webhooks` group) reads `ledgerflow.transfer.events`
  produced by the outbox. Payments never wait for webhooks.
- **Idempotent consumer:** `webhook_deliveries` has `UNIQUE (event_id, endpoint_id)`. Kafka delivers at
  least once, and a retried record skips endpoints that already succeeded, so a customer receives
  each event once per endpoint (from our side; receivers should still de-duplicate on
  `X-LedgerFlow-Event-Id`).
- **Retries then dead letter:** if any endpoint fails, the listener throws. Spring Kafka's
  `DefaultErrorHandler` retries with exponential backoff (1 s, 2 s, 4 s, 8 s in production), then
  publishes the record to `ledgerflow.transfer.events.DLT` and marks the failed deliveries `DEAD`.
  Operators see dead deliveries in the console and can redeliver them.
- **Circuit breaker per endpoint (Resilience4j):** after repeated failures an endpoint is skipped for
  30 s instead of costing a full timeout on every event.
- **No DB connection during HTTP calls:** each status update is a short transaction of its own.
- **Signed requests:** `X-LedgerFlow-Signature: t=<unix>,v1=<HMAC-SHA256(secret, t.body)>`. The timestamp
  lets receivers reject replays.
- **SSRF protection:** only `https`, and the host must not resolve to loopback, private, link-local
  (cloud metadata) or multicast addresses. Checked at registration and before every delivery because
  DNS can change in between.

## Trade-offs
- Retrying in the consumer blocks its partition while backing off. With many failing endpoints, the
  next step is non-blocking retry topics (`@RetryableTopic`), which keep the main topic moving.
- A failing endpoint for one owner delays other events on the same partition during the backoff.
  Acceptable at this scale; retry topics solve it as well.

## Related reliability pieces
- **Live updates (SSE):** a second consumer, with a random group id per instance, so *every* instance
  receives *every* event and forwards it to the browsers connected to it (broadcast, not competing
  consumers).
- **Reconciliation:** nightly (and on demand) check that every cached balance equals its ledger sum and
  that the ledger sums to zero. A PostgreSQL advisory lock guarantees one run at a time across instances.
- **Rate limiting:** Redis fixed-window counters (login/register per IP, money movements and AI calls per
  user). Fails open, because correctness is guaranteed by the database, not by Redis.
