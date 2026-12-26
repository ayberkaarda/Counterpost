# Operations

## Processes and ports

| Port | Purpose | Published by Compose |
|---|---|---|
| 8090 | Web console, which also forwards `/v1` to the API | Yes, on the loopback address |
| 8080 | API and its documentation | Yes, on the loopback address |
| 8081 | `/actuator/health`, `/actuator/prometheus` | No |
| 8180 | Keycloak of the demo stack | Yes, on the loopback address |
| 3000 | Grafana, only with the `observability` profile | Yes, on the loopback address |

The schema is changed by a separate run, `java -jar counterpost.jar migrate`, with the credentials of the owner role. The service itself cannot change the schema.

## Settings

| Variable | Default | Meaning |
|---|---|---|
| `COUNTERPOST_AUTH_ISSUER` | `http://localhost:8180/realms/counterpost` | The identity provider. Tokens must name it, and its keys are found through its metadata |
| `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWKSETURI` | not set | Address of the public keys, only if the service cannot reach the issuer under its public name |
| `COUNTERPOST_DB_POOL_SIZE` | 20 | Database connections |
| `COUNTERPOST_TELEMETRY` | `false` | Sends metrics and traces with OTLP |
| `COUNTERPOST_OTLP` | `http://localhost:4318` | The collector |
| `COUNTERPOST_TRACE_SAMPLING` | 1.0 | Share of requests that are traced. Lower it under load |

## Seeing what happens

```sh
COUNTERPOST_TELEMETRY=true docker compose --profile observability up --build --wait
```

Grafana is on http://localhost:3000 with a dashboard named Counterpost. A trace starts with the HTTP request and continues through the outbox and Kafka into the consumer, because the trace context is stored with the event. Containers log JSON in the Elastic Common Schema, with the trace ID.

| Metric | Meaning | Look into it when |
|---|---|---|
| `counterpost.outbox.waiting`, `counterpost.outbox.age` | Events that are not in Kafka yet, and the age of the oldest. No value if they could not be measured | The age stays above a minute. Kafka is probably unreachable. Money still moves |
| `counterpost.ledger.transactions` | Committed transactions by kind | |
| `counterpost.idempotency.replays` | Requests answered with a stored response | It jumps: a client is retrying a lot |
| `counterpost.transaction.conflicts` | Deadlocks and serialization failures that were retried | It is not zero. All writers lock in the same order, so something new does not |
| `counterpost.payments.expired` | Holds released because they expired | |
| `hikaricp.connections.pending` | Requests waiting for a connection | It stays above zero: one busy account, or a pool that is too small |

## When something is wrong

- **The topic `counterpost.events.dead` has records.** The consumer could not process them. The headers contain the reason. The ledger is not affected; the daily activity of the account is incomplete until the event is processed.
- **Reconciliation reports a mismatch.** Nothing was changed. Compare both sides, then post a reversal or a new transaction, or ask for a corrected file and upload that.
- **Clients get 503.** No connection became free in time. The answer is safe to retry with the same key.
