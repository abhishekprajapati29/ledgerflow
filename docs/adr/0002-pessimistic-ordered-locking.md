# ADR-0002: Pessimistic row locks taken in id order

**Status:** Accepted

## Context
Two concurrent transfers from the same account can both read a balance of 10.00, both decide that
8.00 is affordable, and together overdraw the account (a lost update).

## Options
1. **Optimistic locking** (`@Version`, retry on conflict). Cheap when conflicts are rare. Under
   contention on a hot account (a merchant receiving many payments) most attempts fail and retry,
   so latency and wasted work grow with load.
2. **Pessimistic locking** (`SELECT … FOR UPDATE`). Transfers on the same account queue up instead
   of failing. Risk: deadlocks when A→B and B→A run at the same time.
3. **Atomic SQL update** (`UPDATE … SET balance = balance - x WHERE balance >= x`). Fast, but the
   business rules move into SQL and the ledger entry still needs the resulting balance.

## Decision
Option 2. Both accounts are locked in a **fixed order (ascending UUID)**, which removes the cycle a
deadlock needs. Lock waits are capped at 3 seconds. `@Version` stays on the entity as a safety net,
and a `CHECK (balance_minor >= 0)` constraint on customer accounts is the final guard if
application code is ever wrong.

## Evidence
`ConcurrencyIntegrationTest`:
- 50 parallel 1.00 transfers from a 10.00 balance → exactly 10 succeed, 40 get `insufficient_funds`.
- 40 parallel transfers, half A→B and half B→A → all succeed, no deadlock.

## Consequences
- Throughput on one very hot account is bounded by serial lock hold time (a few ms). If that ever
  limits us, the next step is sharding hot accounts into sub-accounts, not optimistic retries.
