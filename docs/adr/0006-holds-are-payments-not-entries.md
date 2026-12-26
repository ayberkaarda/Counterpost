# ADR-0006: A hold is the state of a payment, not a ledger entry

Status: accepted

## Context

An authorization reserves money without moving it. It could be modelled as a movement to a separate "held" account, or as state beside the ledger.

## Decision

A hold is an open `payment`. The account row stores the sum of its open payments in `held`, and a database trigger keeps it that way. Only a capture writes ledger entries.

- A payment is captured once, in full or in part. The part that is not captured is released at the same moment.
- Exactly one of capture, void and expiry ends the hold. All three lock the payment row first.
- An expired hold cannot be captured, even if the job that releases it has not run yet. The database refuses an expiry before its time and a capture after it.
- Captures are corrected with refunds, in one or more parts, up to the captured amount. A refund needs available money on the payee's account.
- At commit, the database compares what the payment says with what the ledger moved for it.

`GET /v1/payments/{id}/timeline` shows each step with the request that caused it. The step and the idempotency record are written by the same database transaction, and its ID connects them.

## Consequences

- The statement contains only money that moved.
- A balance as of a past time needs the entries and the payments. Both are kept, so the answer is exact.
- Several captures of one authorization are not supported. A shop that ships in parts needs one authorization per shipment.
- After the idempotency record is deleted, the timeline shows the step without its request. After a logical restore into a new cluster, transaction IDs start again, so old steps may lose this connection or show a wrong request. Nothing else depends on it.

## Rejected alternatives

- **A held account per customer.** Moves and releases would be entries that sum to zero as well, but every statement would show two extra movements per payment, and an expiry job would write to the ledger.
