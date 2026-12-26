# ADR-0002: Ledger invariants are enforced by the database as well

Status: accepted

## Context

Checks in application code protect only against that code. A second service, a migration, a manual fix or a bug can write around them.

## Decision

PostgreSQL enforces the ledger rules itself:

- a deferred constraint trigger checks at commit that a transaction has exactly two entries that sum to zero and fit the kind of the transaction;
- an entry is accepted only in the same database transaction that created its ledger transaction;
- triggers reject updates, deletes and truncation;
- the account balance is updated by the entry trigger, never by the application;
- a check constraint keeps the available balance of customer accounts at zero or above.

Migrations run as the schema owner in a separate process that ends before the service starts. The service does not know that password. It runs as a separate role that can insert ledger rows but cannot update or delete them, and cannot write a balance.

## Consequences

- A stored balance cannot drift from the entries through any statement the service is able to issue.
- Triggers cost some throughput on every entry. The benchmark measures the result with triggers on.
- A new kind of transaction with more than two entries, for example one with a fee, needs a change of the trigger.
- The schema owner can still disable a trigger. Access to that role is an operational concern.

## Rejected alternatives

- **Domain checks only.** Fast and simple, but one missed code path is enough to lose the guarantee.
- **Summing the entries for every balance check.** Always right, but the cost grows with the account's history.
