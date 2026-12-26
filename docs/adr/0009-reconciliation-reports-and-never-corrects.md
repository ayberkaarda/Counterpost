# ADR-0009: Reconciliation reports and never corrects

Status: accepted

## Context

A bank or card processor sends a settlement file with the money that it moved. The file and the ledger can disagree: an amount is wrong, a line is missing, a line is unknown. Either side can be the one that is right.

## Decision

`POST /v1/reconciliations?date=…` takes the file of one UTC day as CSV and compares it with the entries of the settlement accounts of that day. The result is stored with its mismatches and never changed. No entry is posted, whatever the result is. A person decides, and a correction is a new transaction like any other (see [ADR-0005](0005-corrections-are-new-entries.md)).

- Before the comparison the settlement accounts are closed up to the end of the day, or up to now for the current day. No entry can appear later in the period that was compared. `coversUntil` says which period that was.
- A file with one bad line is refused as a whole, with the numbers of the bad lines. Half a comparison would look like missing money.
- A transaction that the file names twice is a mismatch, because it can mean that the money moved twice.
- Uploading a corrected file adds a run. The mismatches of an account come from the latest run of each day; earlier runs stay readable.

## Consequences

- The comparison is a pure function in the `domain` module, and a property test checks that the mismatches explain the whole difference between both sides.
- The whole file is held in memory. It is limited to 10 MB and 100,000 lines.
- Transactions are matched by ID only. A processor that does not return our IDs needs a mapping step in front.
