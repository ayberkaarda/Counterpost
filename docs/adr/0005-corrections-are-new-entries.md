# ADR-0005: Corrections are new entries

Status: accepted

## Context

Mistakes happen, and history cannot be changed.

## Decision

A reversal is a new transaction with the same accounts and the opposite amounts. It names the transaction it reverses in a unique column, so each transaction is reversed at most once. Deposits, withdrawals and transfers can be reversed. A reversal cannot.

A reversal obeys the same rules as any other movement: if the customer has already spent the money, it is refused.

## Consequences

- The statement shows both the mistake and its correction.
- A reversal that would overdraw an account needs a decision by a person, for example a deposit from the operator first.
- Undoing a reversal means sending the original movement again as a new request.
