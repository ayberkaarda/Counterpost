# ADR-0003: Ordered row locks instead of SERIALIZABLE

Status: accepted

## Context

Two transfers from the same account must not both spend the same money. PostgreSQL offers two ways to guarantee it: serializable transactions that are aborted and retried on conflict, or explicit row locks.

## Decision

Operations run in `READ COMMITTED` and lock the account rows they touch with `SELECT ... FOR UPDATE`, ordered by account ID. A payment row is locked before the accounts. Deadlocks and serialization failures are retried a bounded number of times with a random pause.

## Consequences

- Contention becomes waiting. Under load on few accounts, work is queued rather than repeated.
- Correctness depends on every writer taking the locks. The check constraint on the account row is the safety net if one does not.
- The settlement account is touched by every deposit and withdrawal of its currency, so these run one after another. If this becomes a limit, the account can be split into several and summed.

## Rejected alternatives

- **SERIALIZABLE.** Simpler to reason about, but the hot settlement account would turn most concurrent deposits into aborted transactions.
- **Optimistic version column.** Same problem: a hot account means many retries.
