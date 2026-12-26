# Benchmarks

The scenarios answer two questions: does the ledger stay correct under load, and what limits the throughput. They are not a capacity promise.

## Method

[`load/run.sh`](../load/run.sh) runs k6 in a container against the Compose stack, through the public API with access tokens. 64 clients send the next request as soon as they have the answer to the last one. After the runs the script waits until all events are published and then checks the ledger with SQL. It fails if one of these is not zero:

- the sum of all accounts;
- customers who spent more than they had;
- accounts whose stored balance differs from the sum of their entries.

| Scenario | What it does |
|---|---|
| `transfers` | Transfers between random pairs of 1,000 accounts |
| `deposits` | Deposits to 1,000 accounts. All of them also lock the one settlement account of the currency |
| `transfers-two-accounts` | All transfers use the same two accounts, in both directions |
| `payments` | Authorize, then capture. Two requests per payment |
| `repeats` | 100 idempotency keys, sent again and again |

## Results

Six runs of 10 seconds per scenario, after a warm-up, on 26 December 2026. Client, service, PostgreSQL, Kafka and Keycloak share one desktop computer: AMD Ryzen 5 7600 (6 cores, 12 threads), 32 GB of memory, Docker Desktop on Windows 11 with 12 processors and 15 GB. Telemetry was off.

**Other programs used three to five processor threads during the measurement, so the spread is large.** The table shows the median and the lowest and highest run.

| Scenario | Requests/s, median | Requests/s, range | p95, range | Failed requests |
|---|---:|---:|---:|---:|
| `transfers` | 535 | 227–1012 | 101–634 ms | 0 |
| `deposits` | 108 | 64–207 | 398–1985 ms | 0 |
| `transfers-two-accounts` | 146 | 113–207 | 417–2148 ms | 0 |
| `payments` | 642 | 361–975 | 104–306 ms | 0 |
| `repeats` | 1471 | 476–2959 | 41–290 ms | 0 |

Every check of the ledger was zero. All events were in Kafka less than a second after the last request.

## What limits the throughput

- **One busy account.** Operations on the same account happen one after the other, and each holds the row lock until its commit is on disk. `deposits` and `transfers-two-accounts` show this limit. It is the price of a balance that is never wrong, see [ADR-0003](adr/0003-row-locks-over-serializable.md). A currency with more deposits than this needs several settlement accounts.
- **Statements per transfer.** A transfer sends about ten statements, and the triggers check every entry again. Nearly all the time in the database goes to waiting for locks and inserting entries.
- **Repeated requests are cheap.** They touch one row and lock no account.

## Run it yourself

```sh
docker compose up --build --wait
SCENARIOS=transfers DURATION=15s load/run.sh   # warm-up
DURATION=10s load/run.sh 3
```

Use a stack without data that you want to keep: the scenarios open thousands of accounts.
