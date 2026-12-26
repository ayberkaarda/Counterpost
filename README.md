<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-dark.svg">
  <img src="docs/images/logo.svg" alt="Counterpost" width="360">
</picture>

**A payment service whose balances are always backed by an append-only double-entry ledger.**

English | [Türkçe](README.tr.md)

[![CI](https://github.com/ayberkaarda/Counterpost/actions/workflows/ci.yml/badge.svg)](https://github.com/ayberkaarda/Counterpost/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

</div>

> **Under construction.** The [project status](#project-status) lists what works today. Everything described below is implemented and tested.

## Quick start

**Requirements:** Docker with Docker Compose.

```sh
git clone https://github.com/ayberkaarda/Counterpost.git
cd Counterpost
docker compose up --build --wait
docker compose run --rm seed   # sample data
```

Compose also starts Keycloak with the demo users `operator`/`operator` and `auditor`/`auditor`. `scripts/smoke.sh` checks a running stack from the outside.

The API is on http://localhost:8080 and its documentation on http://localhost:8080/docs.

```sh
# Amounts are integers in minor units: 25000 is 250.00 EUR
TOKEN=$(scripts/token.sh)
curl -X POST localhost:8080/v1/accounts -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -H "Idempotency-Key: $(uuidgen)" \
  -d '{"id":"CUST-0001","currency":"EUR","name":"Example customer"}'
curl -X POST localhost:8080/v1/deposits -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -H "Idempotency-Key: $(uuidgen)" \
  -d '{"accountId":"CUST-0001","amount":25000,"currency":"EUR"}'
curl -H "Authorization: Bearer $TOKEN" localhost:8080/v1/accounts/CUST-0001/entries
```

## Running tests

```sh
./gradlew build
```

Integration tests start PostgreSQL with Testcontainers, so Docker must be running.

## Project status

| Phase | Scope | Status |
|---|---|---|
| 1 | Accounts, ledger schema, invariants, deposits and withdrawals, balances and statements | Done |
| 2 | Transfers, reversals, idempotency, concurrency control | Done |
| 3 | Holds, capture, void, expiry, refunds | Done |
| 4 | Outbox, Kafka events, idempotent consumer | Done |
| 5 | Reconciliation, security, observability, load tests | Done |
| 6 | Web console | Planned |

## Documentation

| Document | Contents |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Modules, sign convention, balances, database rules, concurrency, failure scenarios |
| [docs/events.md](docs/events.md) | Events, their order and delivery guarantee |
| [docs/operations.md](docs/operations.md) | Ports, settings, metrics and what to do when something is wrong |
| [docs/benchmarks.md](docs/benchmarks.md) | Load tests: method, numbers and what limits them |
| [docs/adr/](docs/adr/) | Decision records |

## License

Released under the [MIT License](LICENSE).
