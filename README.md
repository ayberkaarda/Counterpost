<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-dark.svg">
  <img src="docs/images/logo.svg" alt="Counterpost" width="360">
</picture>

**A payment service whose balances are always backed by an append-only double-entry ledger: money is never created, lost or moved twice, even under concurrency, client retries and process crashes.**

English | [Türkçe](README.tr.md)

[![CI](https://github.com/ayberkaarda/Counterpost/actions/workflows/ci.yml/badge.svg)](https://github.com/ayberkaarda/Counterpost/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

<img src="docs/images/account.png" alt="Account CUST-0417 in the Counterpost console: 1,255.50 available, 341.40 on hold for three payments with Void and Capture buttons, and the statement with the balance after each entry" width="900">

</div>

> **Pre-release.** All six phases are done and covered by integration, crash, load and browser tests. There is no tagged release yet. See [Project status](#project-status).

**Worth a look:**

- **The database refuses to break the rules.** Entries of a transaction must sum to zero, a balance must equal its entries, nothing is ever updated or deleted. Constraints and triggers check this for every writer, and the role of the running service has no privilege to write a balance at all ([ADR-0002](docs/adr/0002-invariants-in-the-database.md)).
- **1,000 concurrent transfers, not one cent lost.** A test sends them over a few accounts and checks that the total is unchanged and nobody is overdrawn. Accounts are locked in ID order, so opposite transfers wait for each other instead of deadlocking ([ADR-0003](docs/adr/0003-row-locks-over-serializable.md)).
- **Sent 50 times, moved once.** The idempotency key is stored in the same database transaction as the money. A repeated request gets the first response, a refusal is remembered too, and the same key for another request is refused ([ADR-0004](docs/adr/0004-idempotency-in-the-same-transaction.md)).
- **Real kill tests.** `CrashTest` runs the packaged service as a process of its own and kills it between commit and publish, between publish and bookkeeping, and again and again under load. No event is lost and no transfer is applied twice ([ADR-0007](docs/adr/0007-transactional-outbox.md)).
- **Random histories.** A property test runs random sequences of deposits, transfers, holds, captures, refunds, reversals and repeated requests against a simple model and compares both after every step.
- **An honest screen when the answer is lost.** If a request gets no answer, the console says that nobody knows whether the money moved, and sends the same request with the same key again. The payment timeline then shows it as received twice, moved once ([ADR-0011](docs/adr/0011-web-console.md)).
- **Reconciliation that never touches the ledger.** A settlement file is compared with the ledger and every difference is explained. The correction stays a decision of a person ([ADR-0009](docs/adr/0009-reconciliation-reports-and-never-corrects.md)).

## Demo

<img src="docs/images/demo.webp" alt="Recording of the console: 150.00 of a hold of 210.00 is captured, the answer gets lost, the same request is sent again, and the timeline shows it as received twice, moved once" width="900">

The recording shows the real console against a running stack. The service carries out a capture, but its answer never reaches the browser. The console sends the same request with the same key again, and the money moves once.

## Features

- **Accounts.** One currency each, for customers and for the outside world. Posted, held and available balance are kept apart.
- **Deposits, withdrawals, transfers.** Integer minor units, no floating point anywhere, also not in the browser.
- **Two-step payments.** Authorize, capture in full or in part, void, expiry of the hold, partial refunds.
- **Reversals.** A mistake is corrected by a new transaction that mirrors the old one, at most once.
- **Statements.** Cursor pagination, the balance after each entry, and the balance as of any time in the past. A balance that was reported for the past can no longer change.
- **Events.** A transactional outbox publishes to Kafka in order per account and payment. An idempotent consumer builds the daily activity of each account ([docs/events.md](docs/events.md)).
- **Reconciliation.** CSV settlement files per day: wrong amounts, missing lines, unknown lines, lines that appear twice.
- **Payment timeline.** Every step with its entries, the request that caused it, how often that request arrived, the balances before and after, and the place of its events in Kafka.
- **Access control.** OAuth 2.0 access tokens with separate scopes for reading, moving money and reconciling.
- **Web console.** Accounts, payments and reconciliation, on a desktop and on a phone. Everything that moves money asks first.

Non-goals: real card processing, card numbers, currency conversion, and accounts for end customers who may see only their own data.

## Architecture

```mermaid
flowchart LR
  subgraph Browser
    UI["Web console<br/>React + TypeScript"]
  end
  KC["Keycloak<br/>access tokens"]
  subgraph Service["Counterpost (one Spring Boot process)"]
    API["REST API<br/>idempotency, scopes"]
    LEDGER["Ledger and payments"]
    REC["Reconciliation"]
    PUB["Outbox publisher"]
    CON["Activity consumer"]
  end
  PG[("PostgreSQL<br/>entries, balances, holds,<br/>idempotency keys, outbox")]
  K[["Kafka<br/>counterpost.events"]]
  OBS["Prometheus / Tempo / Grafana"]

  UI -- "sign in (PKCE)" --> KC
  UI -- REST --> API
  API --> LEDGER & REC
  LEDGER -- "one transaction" --> PG
  REC -- "reads entries, stores the report" --> PG
  PG --> PUB --> K --> CON -- "daily activity" --> PG
  Service -.-> OBS
```

**Critical path: the answer to a capture gets lost**

```mermaid
sequenceDiagram
  participant C as Client
  participant S as Counterpost
  participant DB as PostgreSQL
  participant K as Kafka
  C->>S: POST /v1/payments/{id}/captures, key K1
  S->>DB: insert key K1
  S->>DB: lock payment, then accounts in ID order
  S->>DB: two entries that sum to zero, response, events
  S->>DB: commit (triggers check the rules)
  S--xC: 201, lost on the way
  S->>K: publish PaymentCaptured and HoldReleased
  C->>S: the same request, key K1
  S->>DB: insert key K1: already there
  S-->>C: the first 201, Idempotency-Replayed: true
```

The design with its lock order, sign convention and failure scenarios is in [docs/architecture.md](docs/architecture.md), the reasons are in [docs/adr/](docs/adr/).

## Screenshots

Taken from the running stack with its sample data in a headless browser.

### Account

What can be spent, what is on hold and for which payment, and every entry with the balance after it. One deposit differs from the settlement file, and the statement says so where it stands.

![Account CUST-0417 with its balance, three holds, the statement and the details of a deposit](docs/images/account.png)

### Accounts

All accounts with their available, held and posted balance. The settlement accounts mirror the outside world, so they are negative.

![List of accounts with balances](docs/images/accounts.png)

### Payment timeline

Each step of a payment with its entries, which sum to zero. The capture was received twice and moved money once.

![Timeline of a payment: authorized 180.00, captured 142.50 with 37.50 released, refunded 30.00, each with the request, the balances of the payer and the published events](docs/images/payment.png)

### Payments

Every payment with its status, filterable by account and status.

![List of payments that are on hold, captured, voided and expired](docs/images/payments.png)

### Expired hold

Nobody captured this payment in time. The service released the hold by itself, so there is no request behind that step.

![Timeline of a payment whose hold expired](docs/images/payment-expired.png)

### Confirm before money moves

Every action says in words what it will do. The focus starts on Cancel.

![Confirm dialog of a partial capture](docs/images/capture-dialog.png)

![Confirm dialog of a void](docs/images/void-dialog.png)

### No answer yet

The answer to a capture was lost. The dialog says that nobody knows whether the money moved, shows the key and sends the same request again.

![Dialog after a lost answer with the idempotency key, Leave and Send again](docs/images/lost-answer.png)

### Reconciliation

A settlement file with a wrong amount, a missing line and a line that the ledger does not know.

![Result of a reconciliation run with three mismatches](docs/images/reconciliation.png)

### Refused settlement file

A file with bad lines is refused as a whole, with the number of each bad line.

![Dialog that lists three bad lines of a settlement file](docs/images/upload-errors.png)

### Read-only role

The auditor sees everything and is offered nothing to do.

![The account page for an auditor, without any action](docs/images/auditor.png)

### Phone

<p>
  <img src="docs/images/account-phone.png" alt="The account page on a phone" width="300">
  <img src="docs/images/payment-phone.png" alt="The payment timeline on a phone" width="300">
</p>

## Modules

| Module | Contents |
|---|---|
| `domain` | Money, journals, payments and reconciliation as plain Java. It depends on the JDK only |
| `server` | HTTP, SQL, Kafka, security and scheduling. Each package owns its tables, and architecture tests check who may call whom |
| `web` | The console. Its API types are generated from [docs/openapi.json](docs/openapi.json), which a test keeps current |

## Tech stack

| Area | Choice |
|---|---|
| Language | Java 25, TypeScript |
| Service | Spring Boot 4.2, Spring Security (OAuth 2.0 resource server), explicit SQL with `JdbcClient` ([why](docs/adr/0001-explicit-sql-on-the-write-path.md)) |
| Data | PostgreSQL 18, Flyway |
| Messaging | Apache Kafka 4.4 |
| Console | React 19, Vite, TanStack Query, plain CSS |
| Identity | Keycloak in the demo stack. The service accepts any provider that issues JWTs; the console expects this realm |
| Observability | Micrometer, OpenTelemetry, Grafana |
| Tests | JUnit, jqwik, Testcontainers, ArchUnit, Vitest, Playwright, k6 |

## Quick start

**Requirements:** Docker with Docker Compose, and about 4 GB of free memory.

```sh
git clone https://github.com/ayberkaarda/Counterpost.git
cd Counterpost
docker compose up --build --wait
```

Open http://localhost:8090 and sign in as `operator` with the password `operator`, or as `auditor` with the password `auditor`, who may only read. The stack starts with sample data.

The API is on http://localhost:8080 and its documentation on http://localhost:8080/docs.

```sh
# Amounts are integers in minor units: 25000 is 250.00 EUR
TOKEN=$(scripts/token.sh)
curl -X POST localhost:8080/v1/accounts -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $(uuidgen)" -d '{"id":"CUST-0001","currency":"EUR","name":"Example customer"}'
curl -X POST localhost:8080/v1/deposits -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $(uuidgen)" -d '{"accountId":"CUST-0001","amount":25000,"currency":"EUR"}'
curl -H "Authorization: Bearer $TOKEN" localhost:8080/v1/accounts/CUST-0001/entries
```

`docker compose down -v` stops everything and deletes the data.

## Observability

```sh
COUNTERPOST_TELEMETRY=true docker compose --profile observability up --build --wait
```

Grafana on http://localhost:3000 has a dashboard named Counterpost: transactions by kind, latency, waiting events, repeated requests, database connections. <img src="docs/images/grafana.png" alt="Grafana dashboard under load: waiting events, failed and repeated requests, transactions by kind, latency percentiles, requests by status and database connections" width="900">

One trace covers the HTTP request, the outbox and the consumer behind Kafka. Settings, metrics and what to do when something is wrong: [docs/operations.md](docs/operations.md).

## Benchmarks

`load/run.sh` drives the API with k6 and then checks the ledger with SQL. On one desktop computer that also ran other work, transfers between 1,000 accounts reached 227 to 1,012 requests per second with 64 clients, and 64 to 207 when every request locks the same settlement account. No request failed and every check of the ledger was zero. Method, all numbers and what limits them: [docs/benchmarks.md](docs/benchmarks.md).

## Running tests

```sh
./gradlew build                        # service: formatting, static analysis, all tests; needs Docker
cd web && pnpm install
pnpm lint && pnpm test && pnpm build   # console
pnpm exec playwright test              # console against the running stack
```

`scripts/smoke.sh` checks a running stack from the outside.

## CI

Every pull request has to pass these jobs:

| Job | Checks |
|---|---|
| `build` | Error Prone with warnings as errors, formatting, unit, property, integration and crash tests against real PostgreSQL and Kafka |
| `web` | Types, lint, formatting, component tests, production build |
| `stack` | The Compose stack from the outside: smoke test, a short load test that checks the ledger, browser tests on desktop and phone with accessibility checks |
| `dependencies` | Known vulnerabilities in the locked dependencies of both builds |

## Security notes

- The passwords in `docker-compose.yml` and the demo realm are examples. Do not use them anywhere else.
- The service runs with a database role that cannot change balances, entries or the schema. Migrations run in a process of their own with another role.
- Compose publishes the ports only on the loopback address. Health and metrics are on a separate port that is not published.
- The console keeps the access token in memory only and has a strict content security policy.
- Scopes apply to the whole ledger. Do not give end customers a token.

## Project status

| Phase | Scope | Status |
|---|---|---|
| 1 | Accounts, ledger schema, invariants, deposits and withdrawals, balances and statements | Done |
| 2 | Transfers, reversals, idempotency, concurrency control | Done |
| 3 | Holds, capture, void, expiry, refunds | Done |
| 4 | Outbox, Kafka events, idempotent consumer | Done |
| 5 | Reconciliation, security, observability, load tests | Done |
| 6 | Web console | Done |

### Known limitations

- Operations on one account happen one after the other. A currency with very many deposits needs several settlement accounts.
- A payment can be captured once. The rest of the hold is released.
- One Kafka partition without a leader stops all publishing until it is back. Money still moves.
- Idempotency keys are kept for 30 days. After that the same key is a new request.
- Reconciliation matches by transaction ID and reads a file of up to 10 MB.

## Project structure

```
domain/       rules of money, journals, payments and reconciliation
server/       the service, its migrations and tests
web/          the console
deploy/       demo realm of Keycloak, Grafana dashboard
load/         k6 scenarios and the check of the ledger
scripts/      sample data, smoke test, access token
docs/         architecture, events, operations, benchmarks, decisions
```

## Documentation

| Document | Contents |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Modules, sign convention, balances, database rules, concurrency, failure scenarios |
| [docs/events.md](docs/events.md) | Events, their order and delivery guarantee |
| [docs/operations.md](docs/operations.md) | Ports, settings, metrics and what to do when something is wrong |
| [docs/benchmarks.md](docs/benchmarks.md) | Load tests: method, numbers and what limits them |
| [docs/adr/](docs/adr/) | Decision records |

## Contributing

Issues and pull requests are welcome. Run the tests above first. A change of the API also needs a new `docs/openapi.json` and `pnpm api` in `web`; a test says when it is missing. Migrations that are on `main` are never edited.

## License

Released under the [MIT License](LICENSE).
