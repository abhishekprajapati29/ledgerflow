# ADR-0001: Modular monolith first

**Status:** Accepted

## Context
LedgerFlow has four areas: accounts, transfers, the ledger and event publishing. They could be
separate microservices from day one.

## Decision
Build one deployable application with strict module boundaries (`account`, `ledger`, `transfer`,
`outbox`, `common`). ArchUnit tests enforce them: no cycles between modules, only `outbox` talks
to Kafka, and controllers never use repositories.

## Why
- A transfer must update two balances, write two ledger entries and an outbox row **atomically**.
  Inside one database that is one ACID transaction. Split across services it becomes a saga with
  compensations, which is much more code and many more failure modes, for no benefit at this scale.
- Boundaries enforced at build time keep the option to extract a service later. Extraction would
  start with `outbox` and the future notification consumer, which already talk only through Kafka.

## Consequences
- One database is a shared failure domain. Accepted: it is also the source of the consistency guarantees.
- Scaling is horizontal by running more identical instances. The outbox relay is safe to run on every
  instance thanks to `SKIP LOCKED` (see ADR-0004).
