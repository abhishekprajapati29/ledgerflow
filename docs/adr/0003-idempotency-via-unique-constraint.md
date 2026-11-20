# ADR-0003: Idempotency through a unique constraint

**Status:** Accepted

## Context
Clients retry when a response is lost (timeout, dropped connection, mobile network). Without
protection, a retried transfer pays twice.

## Decision
Every money-moving request requires an `Idempotency-Key` header. The key and a SHA-256 fingerprint of
the request are stored **on the transfer row itself**, protected by `UNIQUE (idempotency_key)`.

1. Look up the key. If found with the same fingerprint, return the original transfer
   (`200`, `Idempotent-Replayed: true`). If found with a different fingerprint, reject with
   `422 idempotency_key_reused`: that is a client bug and must not be hidden.
2. Otherwise execute the transfer. If two identical requests race past step 1, PostgreSQL makes
   the second insert wait on the first one's index entry; when the first commits, the second fails
   with a unique violation, its transaction rolls back (no money moved), and we return the first result.

## Why not Redis or a separate idempotency table?
- Redis `SETNX` is a second system that can disagree with the database (key set, then the DB
  transaction fails, or the reverse). Correctness would depend on TTLs and timing.
- A separate table needs its own in-progress state and recovery. Storing the key on the transfer
  makes "the key exists" and "the money moved" the same fact, committed atomically.

## Evidence
`ConcurrencyIntegrationTest.sameIdempotencyKeyInParallelMovesMoneyExactlyOnce`: 20 parallel requests
with one key → one transfer row, one balance change, all 20 responses carry the same transfer id.

## Consequences
- Failed requests (for example insufficient funds) are not stored, so retrying with the same key
  re-evaluates them. This is deliberate: the client may have added funds in between.
- Keys never expire yet. A cleanup policy (for example 30 days) is on the roadmap.
