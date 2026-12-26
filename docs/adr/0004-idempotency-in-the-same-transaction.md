# ADR-0004: Idempotency records are written in the transaction that moves the money

Status: accepted

## Context

A client that gets no answer has to send its request again. The service must then return the first answer and must not move the money again, even when both requests arrive at the same moment or the process dies in between.

## Decision

Every `POST` requires an `Idempotency-Key`. Keys belong to the client that sent them; requests without a login share one namespace.

1. The request inserts its key as the first statement of the database transaction. A concurrent duplicate waits on the unique index until the first request commits or rolls back.
2. The operation runs behind a savepoint.
3. The response is stored in the same row, then everything commits together.

A duplicate finds the row, compares the SHA-256 of the operation and the parsed request, and returns the stored response with `Idempotency-Replayed: true`. A different request with the same key is refused with `422 idempotency_key_reused`.

A refusal by a business rule is an answer and is stored too: the savepoint undoes the operation, the record stays. Invalid requests (400) and failures of the service (5xx) are not stored, so the same key can be used again.

Records are kept for at least 30 days and then deleted by an hourly job. The period is configurable. The database refuses to delete a record that is younger than a day, or to change a stored response.

## Consequences

- There is no state in which the money has moved but the key is unknown, or the other way round.
- There is no "in progress" status to clean up after a crash.
- A duplicate occupies a database connection while it waits, for at most the lock timeout. After that it gets `503` and can try again.
- A key that is sent again after its record was deleted counts as a new request.

## Rejected alternatives

- **Keys in Redis.** The key and the money would live in two systems. A crash between the two writes breaks the guarantee.
- **Record first, then work in a second transaction.** Needs an "in progress" state, a timeout and a recovery job.
