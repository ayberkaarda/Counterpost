# ADR-0011: The web console is a separate static application

Status: accepted

## Context

Operators need to see an account, decide about holds and look into mismatches. The console moves real money, so a click that is sent twice or an answer that gets lost must be as safe there as in any other client.

## Decision

The console is a React application in `web/`, built to static files and served by nginx, which also forwards `/v1` to the service. It uses only the public API and has no backend of its own.

- **Types come from the API.** They are generated from `docs/openapi.json`. A test fails when that file is not what the service serves.
- **No calculations with money.** Every amount on a screen comes from the API. The console formats integers and reads typed amounts as text, never as floating point.
- **One decision, one key.** The idempotency key belongs to what the user confirmed. While the answer is unknown the key and the content are frozen, and the only way forward is to send exactly the same again. A new key is made only when the ledger has answered.
- **Every action that moves money asks first.** The dialog says what will happen, and the focus starts on Cancel.
- **The access token stays in memory.** The console signs in with the authorization code flow and PKCE. After a reload it asks the identity provider again, which answers without a login while its session lasts.

## Consequences

- A script that is injected into the page could still act as the user while the page is open. The content security policy allows scripts only from the console's own origin.
- An operation without an answer stays in the session storage of the tab, with its key and content, until its outcome is known. It survives navigation, a reload and a new sign-in, and only the same user of the same identity provider sees it. The price is that its content, for example an account name or a reference, is readable for somebody who uses the same tab with developer tools. Losing the key would be worse, because the next attempt could move the money again.
- Closing the tab loses the key. The statement of the account shows whether the money moved.
- A settlement file of more than a million characters is kept only while the page is open. The browser warns before leaving. Comparing a file moves no money.
- Sending again is offered for 23 hours by the clock of the computer. The service keeps keys for at least a day.
- Sending again is possible from a past statement too. It repeats a decision that was already confirmed.
- The console checks scopes only to hide actions. The service decides.
