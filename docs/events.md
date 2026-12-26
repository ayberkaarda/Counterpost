# Events

The service announces every change on the Kafka topic `counterpost.events` (6 partitions). The value is JSON:

```json
{
  "id": "evt_7Q2M4K8Z0B6T1XWR",
  "type": "PaymentCaptured",
  "occurredAt": "2026-01-16T11:20:44.120345Z",
  "data": { "payment": { }, "transaction": { } }
}
```

The headers `event-id` and `event-type` repeat the first two fields, so a consumer can filter without parsing the value. Amounts are integers in minor units.

| Type | Key | Data |
|---|---|---|
| `AccountOpened` | account | `account` |
| `MoneyDeposited`, `MoneyWithdrawn` | customer account | `transaction` |
| `MoneyTransferred` | paying account | `transaction` |
| `TransactionReversed` | the key of the original | `transaction`, with `reverses` |
| `PaymentAuthorized`, `PaymentVoided`, `PaymentExpired` | payment | `payment` |
| `PaymentCaptured`, `PaymentRefunded` | payment | `payment`, `transaction` |
| `HoldReleased` | payment | `paymentId`, `accountId`, `amount`, `currency` |

`payment` and `transaction` have the same form as in the HTTP API.

## What a consumer can rely on

- **No event is lost.** An event is stored in the same database transaction as the change.
- **An event can arrive more than once.** Remember the `id` in the transaction of the effect and ignore repetitions.
- **Events with the same key arrive in order, once repetitions are ignored.** After a crash a batch can appear again as a whole: A, B, A, B. There is no order between different keys.
- **Read with `isolation.level=read_committed`.** Without it, a batch that failed halfway can be seen in part, and the order is no longer certain.
- **Events stay in Kafka for 30 days.** A consumer that is away for longer has missed events and must be rebuilt.
- **Ignore unknown fields and unknown types.** New ones are added without a new version. A field is never removed and never changes its meaning.

## The consumer in this repository

`activity` keeps daily totals per account, available at `GET /v1/accounts/{id}/activity`. It uses only the events, never the ledger tables, so it could run elsewhere.

| Problem | Reaction |
|---|---|
| Database is away | Tries again until it is back, with growing pauses up to 10 seconds |
| Record cannot be read or applied | Three more attempts, then `counterpost.events.dead` and on to the next record |
