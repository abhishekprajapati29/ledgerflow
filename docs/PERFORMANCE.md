# Performance

Measured with [`loadtest/transfers.js`](../loadtest/transfers.js) (k6) against the full
`docker compose --profile app` stack. Every number below is copied from a k6 summary, not estimated.

## Setup, and why these numbers are a floor

- **One 4 vCPU / 15 GB machine runs everything:** the API (1 instance), PostgreSQL, Kafka, Redis,
  Prometheus, Grafana, Jaeger, nginx *and* the k6 load generator. They all compete for the same CPUs.
- Tracing is on at 100% sampling. Every transfer also passes through the Redis rate limiter, with the
  limits raised so that they never reject.
- 50 customers, each pre-funded with 1,000,000.00 USD. Amounts are random between 0.01 and 100.00.
- 10% of transfers are immediately retried with the same `Idempotency-Key`, as a client would after a
  timeout. The test fails if a retry is executed instead of replayed.
- After each run the test logs in as an operator and runs reconciliation. It fails unless every cached
  balance equals its ledger sum and total debits equal total credits.

## Results

| Run | Offered load | Achieved | Transfer p50 | p95 | p99 | Errors | Double payments | Ledger after run |
|---|---|---|---|---|---|---|---|---|
| A | 200 transfers/s + 100 reads/s | 301 req/s | 6.6 ms | 53.5 ms | — | 0 / 38,574 | 0 (2,419 replays) | balanced, 108 accounts |
| B | A + 50/s into **one hot account** | 356 req/s | 6.6 ms | 20.6 ms | 48.7 ms | 0 / 44,556 | 0 (2,400 replays) | balanced, 159 accounts |
| C | 500 + 125 hot + 250 reads (overload) | 660 req/s | 745 ms | 2.51 s | 3.80 s | 0 / 43,678 | 0 (2,245 replays) | balanced, 210 accounts |
| D | same as C, after pipelining the outbox relay | 702 req/s | 682 ms | 2.37 s | 3.63 s | 0 / 46,046 | 0 (2,328 replays) | balanced, 312 accounts |

Run A started on a freshly restarted JVM, which is why its tail (max 740 ms) is worse than B's.

## What the numbers say

**Below saturation (A, B):** single-digit-millisecond medians and p99 under 50 ms. The hot account,
where every payment locks the same row, did not hurt at 50 payments/s: each lock is held only for a
few milliseconds of work inside a short transaction.

**At saturation (C, D):** the box tops out at about 700 requests/s. The system **degrades by getting
slower, not by getting wrong**: zero failed requests, zero double payments, and a balanced ledger.
k6 dropped iterations it could not start in time (it is an open model, so they show up as
`dropped_iterations`, not as errors). Prometheus showed up to 708 requests waiting for one of the 20
pooled database connections, which together with the shared CPU is the bottleneck.

**A bottleneck found and fixed:** in run C the outbox backlog (events committed but not yet in Kafka)
peaked at **37,270**. The relay sent one record and waited for its acknowledgement before sending the
next, so event throughput was capped by Kafka round trips. It now sends the whole claimed batch and
then waits for the acknowledgements in order. The idempotent producer keeps per-partition order with
requests in flight, so events for one aggregate still arrive in order. In run D, at the same offered
load, the backlog peaked at **2,117**, about 17× lower. This matters for webhook and live-update
freshness, not for API latency.

## What this does not show

- Horizontal scaling. The design supports several API instances (ordered row locks, `SKIP LOCKED`
  relay, per-instance broadcast consumers for live updates), but every run here used one instance on one box.
- Production hardware. A separate database host, a tuned pool size and a real Kafka cluster would
  move the saturation point; by how much has not been measured.
- Long-run behaviour (hours). Each run lasted 1–2 minutes.

## Reproduce

```bash
RATE_LIMIT_AUTH_PER_IP=100000 RATE_LIMIT_MONEY_PER_USER=100000 docker compose --profile app up -d --build
docker run --rm -i --network host -e OPERATOR_PASSWORD=ops-password-change-me \
  -e RATE=200 -e HOT_RATE=50 -e DURATION=2m grafana/k6:1.3.0 run - < loadtest/transfers.js
```

Watch it in Grafana at http://localhost:3001 while it runs.
