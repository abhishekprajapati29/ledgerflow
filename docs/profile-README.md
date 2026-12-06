<!--
  Draft for github.com/abhishekprajapati29/abhishekprajapati29 (the profile README repository).
  Create a public repo with exactly your username as its name, and put this file in it as README.md.
  Edit the first line to taste; replace the LinkedIn placeholder with your URL.
-->

# Hi, I'm Abhishek 👋

Full-stack engineer with 5 years of experience building backend systems in **Java and Spring Boot** and
product frontends in **React and TypeScript**. Currently a Software Engineer at **Lumel Technologies**.

I like the part of software where correctness is not optional: money, concurrency, and systems that
have to behave well when something fails.

### Featured project: [LedgerFlow](https://github.com/abhishekprajapati29/ledgerflow)

A full-stack payments platform on a double-entry ledger, built to show how payment systems stay
correct under concurrency and failure, with a test proving each guarantee:

- **Exactly-once money movement**: idempotency keys enforced by the database, 0 double payments across 9,000+ retries under load
- **No lost events**: transactional outbox → Kafka, idempotent consumers, signed webhooks with retries and a dead-letter queue
- **Concurrency without deadlocks**: ordered row locks, proven by parallel A→B / B→A transfer tests
- **Security**: JWT with rotating refresh tokens and reuse detection, role and ownership checks, audit log
- **Grounded AI**: "explain this account" answers cite real ledger entries, and invented citations are rejected in code
- **Operable**: OpenTelemetry traces that follow a payment through the outbox into Kafka, Prometheus alerts, Grafana, and k6 load tests with published numbers

`Java 21` `Spring Boot 4` `PostgreSQL` `Kafka` `Redis` `React 19` `TypeScript` `Testcontainers` `Docker` `OpenTelemetry`

### Tech I work with

**Backend:** Java, Spring Boot, Spring Security, JPA/Hibernate, PostgreSQL, Kafka, Redis, REST, OpenAPI
**Frontend:** React, TypeScript, TanStack Query, Vite
**Quality & ops:** JUnit 5, Testcontainers, ArchUnit, Vitest, Playwright, Docker, GitHub Actions, Prometheus, Grafana, k6

### Reach me

[LinkedIn](https://www.linkedin.com/in/<your-handle>)
