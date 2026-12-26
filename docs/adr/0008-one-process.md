# ADR-0008: Publisher and consumer run in the service process

Status: accepted

## Context

The outbox publisher and the activity consumer could be services of their own.

## Decision

Everything runs in one process until a requirement needs a second one. The consumer still behaves like a stranger: it reads from Kafka, not from the ledger tables, and architecture tests keep it from calling the ledger code.

## Consequences

- One artifact to build, deploy and observe.
- A slow consumer shares the connection pool with the API. It uses three threads at most.
- To split the consumer out, move its package and its two tables. The contract in [events.md](../events.md) stays.
