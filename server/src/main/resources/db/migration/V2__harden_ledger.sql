-- Closes gaps in the rules of V1.

-- 1. A balance that was reported for a point in time is final. The account remembers up to when it was reported or
--    posted, and entries must be later than that, even if the clock goes back or a writer supplies its own time.
alter table account rename column last_posted_at to closed_until;

-- 2. INSERT ... ON CONFLICT DO NOTHING runs BEFORE triggers for rows that it then skips. The balance may therefore
--    only change in an AFTER trigger, which does not run for skipped rows.
create or replace function ledger_entry_apply() returns trigger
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
    -- A time far ahead would close the account to everyone else until then.
    if txn.posted_at > clock_timestamp() + interval '1 hour' then
        raise exception 'transaction % is in the future', new.transaction_id
            using errcode = 'integrity_constraint_violation';
    end if;

    select a.entry_count + 1, a.posted + new.amount into new.account_seq, new.balance_after
      from public.account a
     where a.id = new.account_id and a.closed_until < txn.posted_at
       for update;
    if not found then
        raise exception 'account % is missing or closed until after %', new.account_id, txn.posted_at
            using errcode = 'integrity_constraint_violation';
    end if;

    new.posted_at := txn.posted_at;
    return new;
end
$$;

create function ledger_entry_applied() returns trigger
    language plpgsql security definer set search_path = pg_catalog, public as
$$
begin
    update public.account a
       set posted = new.balance_after, entry_count = new.account_seq, closed_until = new.posted_at
     where a.id = new.account_id and a.entry_count = new.account_seq - 1;
    if not found then
        raise exception 'entries of account % are out of order', new.account_id
            using errcode = 'integrity_constraint_violation';
    end if;
    return null;
end
$$;

create trigger ledger_entry_applied
    after insert on ledger_entry
    for each row execute function ledger_entry_applied();

-- Closes the account up to a time (now if null), so that the balance at that time can no longer change.
-- Returns the time, or null if it is in the future or there is no such account.
create function close_account_until(account_id text, until timestamptz) returns timestamptz
    language plpgsql security definer set search_path = pg_catalog, public as
$$
declare
    closed timestamptz;
    latest timestamptz;
begin
    select a.closed_until into closed from public.account a where a.id = account_id;
    if until <= closed then
        return until;
    end if;
    -- Waits for writers at work on the account; they may still commit an entry before `until`.
    select a.closed_until into closed from public.account a where a.id = account_id for update;
    latest := greatest(clock_timestamp(), closed);
    if closed is null or until > latest then
        return null;
    end if;
    until := coalesce(until, latest);
    update public.account a set closed_until = greatest(closed, until) where a.id = account_id;
    return until;
end
$$;

revoke execute on function close_account_until(text, timestamptz) from public;
grant execute on function close_account_until(text, timestamptz) to ${app_role};

-- 3. The entries must also fit the kind of the transaction. Replaces the plain sum check, still checked at commit.
create or replace function ledger_transaction_balances() returns trigger
    language plpgsql set search_path = pg_catalog, public as
$$
declare
    txn_id  text;
    txn     public.ledger_transaction;
    entries bigint;
    total   numeric;
    debit   text;
    credit  text;
begin
    if tg_table_name = 'ledger_transaction' then
        txn_id := new.id;
    else
        txn_id := new.transaction_id;
    end if;
    select count(*), coalesce(sum(e.amount), 0),
           min(a.type) filter (where e.amount < 0), min(a.type) filter (where e.amount > 0)
      into entries, total, debit, credit
      from public.ledger_entry e join public.account a on a.id = e.account_id
     where e.transaction_id = txn_id;
    if entries <> 2 or total <> 0 then
        raise exception 'transaction % does not balance: % entries, sum %', txn_id, entries, total
            using errcode = 'integrity_constraint_violation';
    end if;

    select * into txn from public.ledger_transaction t where t.id = txn_id;
    if (debit, credit) is distinct from (case txn.kind when 'DEPOSIT' then 'SYSTEM' else 'CUSTOMER' end,
                                         case txn.kind when 'WITHDRAWAL' then 'SYSTEM' else 'CUSTOMER' end) then
        raise exception 'transaction % is not a valid %: debit %, credit %', txn_id, txn.kind, debit, credit
            using errcode = 'integrity_constraint_violation';
    end if;
    return null;
end
$$;
