# ADR-0007: Events go through an outbox table

Status: accepted

## Context

A change in PostgreSQL and a message to Kafka cannot be committed together. If the service writes to both, a crash in between loses an event or announces something that did not happen.

## Decision

Each change adds its events to `outbox_event` in the same database transaction. A publisher in the same process reads waiting events in order, sends up to 500 of them in one Kafka transaction and then marks them with their partition and offset.

- A database advisory lock makes sure that only one instance publishes at a time.
- A crash after sending and before marking repeats the batch. Consumers drop repetitions by event ID.
- A batch that fails halfway is aborted in Kafka, so consumers never see its events out of order.
- Events of one key are added under a lock that all writers of that key take: the payment row, or the paying account. Their sequence is therefore the order in which they happened.

Published events are kept for 30 days, because the payment timeline shows where they are in Kafka.

## Consequences

- Money moves while Kafka is away. Events arrive later.
- Delivery is at least once. Every consumer needs to remember what it has applied.
- Events are at most about 200 ms behind in a quiet system, because the publisher polls.
- A batch covers all partitions. If one of them has no leader, publishing stops for all until it is back.
- A crash in the middle of a batch leaves a Kafka transaction open. Consumers do not see anything behind it until the broker gives it up after 15 to 25 seconds. Nothing is lost, but events are late.
- Publishing has the limit of one publisher. The benchmark shows how far that is from the limit of the ledger.

## Rejected alternatives

- **Change data capture with Debezium.** No polling and no publisher code, but one more system to run, and the events would follow the tables instead of the domain.
- **Send to Kafka after the commit.** Loses the event if the process dies in between. The crash test in this repository exists for exactly this case.
