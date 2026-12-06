# ADR-0008: Observability: metrics, traces and alerts

## Status

Accepted

## Context

A payment system has to answer three questions quickly: is money correct, is it moving, and where is
time going. The outbox makes the third question harder, because a transfer's work happens in two places
at two times: the HTTP request commits, and a relay publishes the event later on another thread.

## Decision

- **Metrics:** Micrometer, scraped by Prometheus. Besides HTTP and JVM metrics, the domain exports what
  on-call actually needs: transfers by type and currency, rejections by reason, idempotent replays,
  outbox backlog, reconciliation mismatches, webhook outcomes, rate-limit rejections, AI explanations
  by source. HTTP latency is exported as a histogram, so p95 and p99 are computed in Prometheus across
  instances instead of being averaged per instance.
- **Alerts** ([infra/alerts.yml](../../infra/alerts.yml)) page on correctness first: any reconciliation
  mismatch, a growing outbox backlog, then 5xx rate. Latency and pool saturation open tickets.
- **Traces:** Spring Boot's OpenTelemetry starter exports over OTLP (Jaeger in compose). The outbox stores
  the W3C `traceparent` of the request that wrote each event, and the relay publishes inside a span with
  that parent. Kafka observations carry the context in record headers. So one trace covers request →
  commit → publish → consumer. An integration test checks that a client-supplied `traceparent` reaches
  the Kafka record.
- **Noise:** actuator requests and the sub-second scheduled polls are not traced.

## Consequences

- A slow or stuck event can be followed from the API call that caused it.
- Traces are sampled at 100% by default (`TRACING_SAMPLING_PROBABILITY`); production should lower it.
- Spans are exported only when an OTLP endpoint is configured, so tests and local runs need no collector.
