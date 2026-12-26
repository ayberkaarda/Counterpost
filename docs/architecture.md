# Architecture

Counterpost is a payment service whose balances are always backed by an append-only double-entry ledger. This document describes the design; the reasons behind the larger choices are in [adr/](adr/).

## Shape

One Spring Boot process, one PostgreSQL database, one Kafka topic. The service is split in two Gradle modules so that the boundary is checked by the compiler, not by convention. The console is a client like any other:

| Module | Contents | May depend on |
|---|---|---|
| `domain` | Money, journals, payments and their rules | The JDK only |
| `server` | HTTP, SQL, Kafka, security, scheduling | `domain`, Spring |
| `web` | The console, static files behind nginx ([ADR-0011](adr/0011-web-console.md)) | The public API |

Inside `server` each package owns its tables. Architecture tests fail the build when a package reaches into another one that it should not know.

## Sign convention

An entry amount is a signed integer in minor units. A credit is positive and a debit is negative. A customer account is a liability of the operator, so a credit raises what the customer can spend. Every transaction has at least two entries and they add up to zero.

A deposit of 250.00 EUR is therefore:

| Account | Amount |
|---|---:|
| `SYS-SETTLE-EUR` | -25000 |
| `CUST-0417` | +25000 |

The settlement account mirrors the outside world. It may go negative; customer accounts may not.

## Balances

- **Posted** is the sum of the account's entries.
- **Held** is the sum of its authorized payments that are neither captured, voided nor expired.
- **Available** is posted minus held. It never drops below zero on a customer account.

`posted` and `held` are stored on the account row so that a check does not have to sum the history. The application cannot write either column: database triggers derive them from inserted entries and payment state changes, and the runtime role has no privilege on them.

## What the database enforces

The rules exist twice on purpose. The domain gives a good error message; the database makes the rule hold for every writer.

| Rule | Mechanism |
|---|---|
| Entries of a transaction sum to zero and fit its kind, for example a deposit debits a system account | Deferred constraint trigger, checked at commit |
| A reversal mirrors the original | The same trigger |
| No entry can join a transaction that is already committed | The transaction row stores its database transaction ID; the entry trigger compares it |
| Entries and transactions are never changed or removed | Triggers on update, delete and truncate; no such privilege for the runtime role |
| One currency per transaction and account | Composite foreign keys that include the currency |
| No overdraft | Check constraint on the account row |
| A transaction is reversed at most once | Unique constraint |
| Held is the sum of the open payments | Trigger on the payment table, the only code that changes it |
| A payment says what the ledger moved for it | Deferred constraint trigger, checked at commit |
| A payment is captured at most once, a closed payment never reopens | Unique index and trigger |

## Concurrency

Every operation runs in one `READ COMMITTED` transaction and takes row locks before it reads what it decides on:

1. the payment row, if there is one;
2. the account rows, always in ascending ID order.

All writers follow the same order, so two operations on the same accounts wait for each other instead of deadlocking. Deadlocks and serialization failures are still retried a bounded number of times.

`posted_at` is taken after the locks are held, so it never goes backwards within an account. A balance as of a time in the past is final. The query first closes the account up to that time: it waits for writers at work on the account and records the time on the account row. The database refuses entries at or before it, even if the clock goes back. The statement as of a time closes the account in the same way, so its entries always add up to that balance.

No balance goes beyond 2^53 - 1 minor units in either direction (`account_balance_limit`). Browsers and many other clients read JSON numbers as doubles, which are exact only up to there.

## Reconciliation

A settlement file is compared with the entries of the settlement accounts of one UTC day. Amounts are seen from outside: money that came in is positive. The comparison is a pure function in `domain`; its result is stored and nothing else changes. See [ADR-0009](adr/0009-reconciliation-reports-and-never-corrects.md).

## Security

Every call under `/v1` needs an access token with the scope for the kind of work, see [ADR-0010](adr/0010-access-tokens-and-scopes.md). The database is the second line: the role of the running service cannot change balances, entries or the schema.

## Main failure scenarios

| Failure | Outcome |
|---|---|
| Client times out and sends the request again | The stored response is returned; money moves once |
| Two identical requests arrive together | The second waits on the idempotency key, then gets the first one's response |
| Same key, different request | Refused with `422 idempotency_key_reused` |
| Process dies before commit | Nothing happened: no entries, no idempotency record, no event |
| Process dies after commit, before publishing | The event is in the outbox and is published after the restart |
| Process dies after publishing, before marking the event | The event is published again; consumers drop it by event ID |
| Two transfers in opposite directions | Same lock order, so no deadlock |
| Capture races with void or expiry | Both lock the payment row; the second sees the final state and is refused |
| Settlement file disagrees with the ledger | The mismatch is reported; the ledger is never changed by reconciliation |
