# ADR-0010: Access tokens from an identity provider, one scope per kind of work

Status: accepted

## Context

The service moves money, so it must know who calls. Storing passwords or API keys in it would add a second security-critical system to maintain.

## Decision

The service is an OAuth 2.0 resource server. It accepts JWT access tokens that are signed by the configured issuer, not expired and meant for the audience `counterpost-api`. It keeps no session and no user table.

| Scope | Allows |
|---|---|
| `ledger:read` | Every `GET` under `/v1` |
| `ledger:write` | Accounts, deposits, withdrawals, transfers, reversals, payments |
| `reconciliation:write` | Uploading settlement files |

Everything that is not listed is denied, except the API documentation. The subject of the token is the client that idempotency keys belong to (see [ADR-0004](0004-idempotency-in-the-same-transaction.md)). Health and metrics are on a second port that Compose does not publish.

The Compose stack contains Keycloak with a demo realm: `operator` may do everything, `auditor` may only read, and the client `demo-service` is used by the scripts. Their passwords are in the repository and must not be used anywhere else.

## Consequences

- The service works with any provider that issues JWTs with these scopes. Keycloak is a choice of the demo stack, and the console expects its realm and client.
- A token stays valid until it expires, even if the user is disabled. The demo realm issues tokens for five minutes.
- Scopes apply to the whole ledger. There is no rule yet that limits a client to certain accounts, so the API is for back-office systems and staff, not for end customers.
