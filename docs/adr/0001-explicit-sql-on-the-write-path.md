# ADR-0001: Explicit SQL with JdbcClient on the ledger write path

Status: accepted

## Context

The write path depends on details that an object-relational mapper hides: which rows are locked and in which order, which statement runs first, and what the database computes. These details decide whether money is safe.

## Decision

All data access uses Spring's `JdbcClient` with SQL written by hand. There is no ORM.

## Consequences

- Every lock and every statement is visible in the code that relies on it.
- Triggers and `RETURNING` clauses can be used without fighting a persistence context that caches old values.
- Row mapping is written by hand. The schema is small, so the cost is low.
- A typo in SQL is found by an integration test, not by the compiler.

## Rejected alternatives

- **jOOQ.** It gives type-safe SQL and would also have worked. It needs code generation against a migrated database in every build, including the image build. With this few tables, that costs more than it saves.
- **JPA and Hibernate.** Flush order and dirty checking are the wrong defaults for an append-only ledger, and an entity suggests that an entry can be modified.
