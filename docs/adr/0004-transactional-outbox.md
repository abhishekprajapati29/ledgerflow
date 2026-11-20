# ADR-0004: Transactional outbox for Kafka events

**Status:** Accepted

## Context
Other systems (notifications, analytics, the AI feature) need to know when money moves. Publishing to
Kafka directly inside the request has two failure modes:
- DB commit succeeds, Kafka send fails → event lost forever.
- Kafka send succeeds, DB commit fails → consumers hear about a transfer that never happened.

## Decision
Write the event to an `outbox_events` table **in the same transaction** as the transfer. A scheduled
`OutboxRelay` then:
1. claims a batch with `SELECT … FOR UPDATE SKIP LOCKED`, so many app instances can run the relay
   without double-publishing or blocking each other,
2. sends each event to Kafka (`acks=all`, idempotent producer), keyed by aggregate id so per-account
   and per-transfer order is kept,
3. marks it published. On a send failure it records the error and stops the batch to keep ordering.

## Delivery guarantee
**At least once.** A crash after Kafka acknowledges but before the row is marked published causes a
re-send. Every message carries an `eventId` header so consumers can de-duplicate. Exactly-once across
a database and Kafka would need distributed transactions, which cost more than de-duplication.

## Alternatives considered
- **Debezium / CDC** reading the Postgres WAL: lower latency and no polling, but adds Kafka Connect
  to operate. A good upgrade path; the table format is already Debezium-outbox compatible in spirit.
- **Spring `@TransactionalEventListener` + send after commit**: still loses events on a crash
  between commit and send.

## Consequences
- Up to one poll interval (500 ms) of publish latency.
- Published rows accumulate; a retention job is on the roadmap.
