-- Comparisons of the ledger with the settlement file of a day. They report and never correct.
create table reconciliation (
    seq           bigint generated always as identity unique,
    id            text collate "C" primary key check (id ~ '^rec_[0-9A-Z]{16}$'),
    day           date        not null,
    -- Ledger transactions up to this time were compared. Before the end of the day if the day was not over.
    covers_until  timestamptz not null,
    file_sha256   text        not null check (file_sha256 ~ '^[0-9a-f]{64}$'),
    file_lines    integer     not null check (file_lines >= 0),
    matched       integer     not null check (matched >= 0),
    mismatches    integer     not null check (mismatches >= 0),
    created_at    timestamptz not null default clock_timestamp()
);

create index reconciliation_day on reconciliation (day, covers_until desc, seq desc);

create table reconciliation_mismatch (
    reconciliation_id text collate "C" not null references reconciliation (id),
    position          integer not null,
    kind              text    not null check (kind in ('AMOUNT_DIFFERS', 'CURRENCY_DIFFERS', 'MISSING_IN_FILE',
                                                       'MISSING_IN_LEDGER', 'DUPLICATE_LINE')),
    line_id           text,
    transaction_id    text collate "C" not null,
    account_id        text collate "C" references account (id),
    ledger_amount     bigint,
    ledger_currency   char(3),
    file_amount       bigint,
    file_currency     char(3),
    primary key (reconciliation_id, position)
);

create index reconciliation_mismatch_account on reconciliation_mismatch (account_id);

create trigger reconciliation_append_only
    before update or delete on reconciliation for each row execute function reject_change();
create trigger reconciliation_mismatch_append_only
    before update or delete on reconciliation_mismatch for each row execute function reject_change();

grant select, insert on reconciliation, reconciliation_mismatch to ${app_role};
