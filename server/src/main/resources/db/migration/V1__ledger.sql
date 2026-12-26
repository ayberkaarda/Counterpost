-- The ledger: accounts, transactions and entries, with the rules that keep them consistent (docs/adr/0002).
-- Runs as the schema owner. The service connects as ${app_role}, which cannot change history or balances.

create table account (
    id             text collate "C" primary key check (id ~ '^[A-Z0-9][A-Z0-9-]{2,31}$'),
    type           text        not null check (type in ('CUSTOMER', 'SYSTEM')),
    currency       char(3)     not null check (currency ~ '^[A-Z]{3}$'),
    name           text        not null check (length(name) between 1 and 100),
    posted         bigint      not null default 0,
    held           bigint      not null default 0,
    entry_count    bigint      not null default 0,
    last_posted_at timestamptz not null default '-infinity',
    opened_at      timestamptz not null default clock_timestamp(),
    unique (id, currency),
    constraint account_held_not_negative check (held >= 0),
    constraint account_no_overdraft check (type = 'SYSTEM' or posted - held >= 0),
    constraint account_system_has_no_holds check (type = 'CUSTOMER' or held = 0),
    constraint account_system_prefix check ((type = 'SYSTEM') = starts_with(id, 'SYS-'))
);

create table ledger_transaction (
    id        text collate "C" primary key check (id ~ '^txn_[0-9A-Z]{16}$'),
    kind      text        not null,
    currency  char(3)     not null,
    reference text        check (length(reference) between 1 and 140),
    posted_at timestamptz not null,
    -- The database transaction that wrote this row. Entries are accepted only from the same one.
    xid       xid8        not null default pg_current_xact_id(),
    unique (id, currency),
    constraint ledger_transaction_kind check (kind in ('DEPOSIT', 'WITHDRAWAL'))
);

create index ledger_transaction_posted_at on ledger_transaction (posted_at);

create table ledger_entry (
    id             bigint generated always as identity primary key,
    transaction_id text collate "C" not null,
    account_id     text collate "C" not null,
    currency       char(3)     not null,
    -- Signed minor units: a credit is positive, a debit is negative.
    amount         bigint      not null check (amount <> 0),
    -- Filled by the trigger: position in the account's history and the posted balance after this entry.
    account_seq    bigint      not null,
    balance_after  bigint      not null,
    posted_at      timestamptz not null,
    unique (account_id, account_seq),
    unique (transaction_id, account_id),
    foreign key (transaction_id, currency) references ledger_transaction (id, currency),
    foreign key (account_id, currency) references account (id, currency)
);

create index ledger_entry_account_time on ledger_entry (account_id, posted_at, account_seq);

-- Applies a new entry to its account. This is the only code that changes a posted balance.
create function ledger_entry_apply() returns trigger
    language plpgsql security definer set search_path = pg_catalog, public as
$$
declare
    txn public.ledger_transaction;
begin
    select * into txn from public.ledger_transaction t where t.id = new.transaction_id;
    if not found or txn.xid <> pg_current_xact_id() then
        raise exception 'transaction % is closed for new entries', new.transaction_id
            using errcode = 'integrity_constraint_violation';
    end if;

    update public.account a
       set posted         = a.posted + new.amount,
           entry_count    = a.entry_count + 1,
           last_posted_at = txn.posted_at
     where a.id = new.account_id
       and a.last_posted_at <= txn.posted_at
    returning a.entry_count, a.posted into new.account_seq, new.balance_after;
    if not found then
        raise exception 'account % is missing or has a later entry', new.account_id
            using errcode = 'integrity_constraint_violation';
    end if;

    new.posted_at := txn.posted_at;
    return new;
end
$$;

create trigger ledger_entry_apply
    before insert on ledger_entry
    for each row execute function ledger_entry_apply();

-- Checked at commit, when every entry of the transaction is in place.
create function ledger_transaction_balances() returns trigger
    language plpgsql set search_path = pg_catalog, public as
$$
declare
    txn_id  text;
    entries bigint;
    total   numeric;
begin
    if tg_table_name = 'ledger_transaction' then
        txn_id := new.id;
    else
        txn_id := new.transaction_id;
    end if;
    select count(*), coalesce(sum(e.amount), 0) into entries, total
      from public.ledger_entry e where e.transaction_id = txn_id;
    if entries < 2 or total <> 0 then
        raise exception 'transaction % does not balance: % entries, sum %', txn_id, entries, total
            using errcode = 'integrity_constraint_violation';
    end if;
    return null;
end
$$;

create constraint trigger ledger_transaction_balances
    after insert on ledger_transaction deferrable initially deferred
    for each row execute function ledger_transaction_balances();

create constraint trigger ledger_entry_balances
    after insert on ledger_entry deferrable initially deferred
    for each row execute function ledger_transaction_balances();

create function reject_change() returns trigger
    language plpgsql as
$$
begin
    raise exception '% is append-only', tg_table_name using errcode = 'integrity_constraint_violation';
end
$$;

create trigger ledger_transaction_append_only
    before update or delete on ledger_transaction for each row execute function reject_change();
create trigger ledger_transaction_no_truncate
    before truncate on ledger_transaction for each statement execute function reject_change();
create trigger ledger_entry_append_only
    before update or delete on ledger_entry for each row execute function reject_change();
create trigger ledger_entry_no_truncate
    before truncate on ledger_entry for each statement execute function reject_change();

-- Least privilege for the service. No update on balances, no update or delete on history.
-- `name` is updatable because SELECT ... FOR UPDATE needs the update privilege on at least one column.
grant select on account, ledger_transaction, ledger_entry to ${app_role};
grant insert (id, type, currency, name) on account to ${app_role};
grant update (name) on account to ${app_role};
grant insert (id, kind, currency, reference, posted_at) on ledger_transaction to ${app_role};
grant insert (transaction_id, account_id, currency, amount) on ledger_entry to ${app_role};
