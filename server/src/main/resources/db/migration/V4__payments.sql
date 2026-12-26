-- Two-step payments: a hold on the payer's account, then one capture, a void or an expiry, then refunds.

create table payment (
    seq           bigint generated always as identity unique,
    id            text collate "C" primary key check (id ~ '^pay_[0-9A-Z]{16}$'),
    payer         text collate "C" not null,
    payee         text collate "C" not null,
    currency      char(3)     not null,
    amount        bigint      not null check (amount > 0),
    status        text        not null default 'AUTHORIZED',
    captured      bigint      not null default 0,
    refunded      bigint      not null default 0,
    reference     text        check (length(reference) between 1 and 140),
    authorized_at timestamptz not null check (isfinite(authorized_at)),
    expires_at    timestamptz not null check (isfinite(expires_at)),
    -- When the hold ended, for whatever reason.
    closed_at     timestamptz check (isfinite(closed_at)),
    foreign key (payer, currency) references account (id, currency),
    foreign key (payee, currency) references account (id, currency),
    constraint payment_two_accounts check (payer <> payee),
    constraint payment_status check (status in ('AUTHORIZED', 'CAPTURED', 'VOIDED', 'EXPIRED')),
    constraint payment_open check ((status = 'AUTHORIZED') = (closed_at is null)),
    constraint payment_captured check (captured between 0 and amount and (status = 'CAPTURED') = (captured > 0)),
    constraint payment_refunded check (refunded between 0 and captured),
    constraint payment_times check (expires_at > authorized_at and closed_at >= authorized_at)
);

create index payment_payer on payment (payer, seq desc);
create index payment_payee on payment (payee, seq desc);
create index payment_expiry on payment (expires_at) where status = 'AUTHORIZED';

alter table ledger_transaction drop constraint ledger_transaction_kind;
alter table ledger_transaction
    add constraint ledger_transaction_kind
        check (kind in ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER', 'REVERSAL', 'CAPTURE', 'REFUND')),
    add column payment_id text collate "C" references payment (id),
    add constraint ledger_transaction_payment check ((kind in ('CAPTURE', 'REFUND')) = (payment_id is not null));

create index ledger_transaction_payment_id on ledger_transaction (payment_id) where payment_id is not null;
create unique index ledger_transaction_one_capture on ledger_transaction (payment_id) where kind = 'CAPTURE';
grant insert (payment_id) on ledger_transaction to ${app_role};

-- Keeps account.held equal to the sum of open payments. This is the only code that changes it. A change of the hold
-- must be later than any balance that was already reported, exactly like an entry.
create function payment_hold() returns trigger
    language plpgsql security definer set search_path = pg_catalog, public as
$$
declare
    change bigint;
    at     timestamptz;
begin
    if tg_op = 'INSERT' then
        if new.status <> 'AUTHORIZED' or new.refunded <> 0 then
            raise exception 'a payment starts as an authorization' using errcode = 'integrity_constraint_violation';
        end if;
        if exists (select from public.account a where a.id in (new.payer, new.payee) and a.type <> 'CUSTOMER') then
            raise exception 'payments are between customers' using errcode = 'integrity_constraint_violation';
        end if;
        change := new.amount;
        at := new.authorized_at;
    else
        if (new.seq, new.id, new.payer, new.payee, new.currency, new.amount, new.reference, new.authorized_at,
            new.expires_at) is distinct from (old.seq, old.id, old.payer, old.payee, old.currency, old.amount,
            old.reference, old.authorized_at, old.expires_at) then
            raise exception 'payment % cannot be rewritten', old.id using errcode = 'integrity_constraint_violation';
        end if;
        if old.status <> 'AUTHORIZED' then
            if (new.status, new.captured, new.closed_at) is distinct from (old.status, old.captured, old.closed_at)
                    or new.refunded < old.refunded then
                raise exception 'payment % is already %', old.id, old.status
                    using errcode = 'integrity_constraint_violation';
            end if;
            return null;
        end if;
        if new.status = 'AUTHORIZED' then
            return null;
        end if;
        -- A hold ends early by capture or void, and by expiry only when its time has come. The time given must be the
        -- present: neither a capture dated back before the expiry nor an expiry dated ahead is accepted.
        if (new.status = 'EXPIRED') <> (new.closed_at >= old.expires_at)
                or (new.status = 'EXPIRED' and clock_timestamp() < old.expires_at)
                or new.closed_at < clock_timestamp() - interval '1 minute' then
            raise exception 'payment % expires at %, it cannot be % at %',
                old.id, old.expires_at, new.status, new.closed_at using errcode = 'integrity_constraint_violation';
        end if;
        change := -old.amount;
        at := new.closed_at;
    end if;

    if at > clock_timestamp() + interval '1 hour' then
        raise exception 'payment % is in the future', new.id using errcode = 'integrity_constraint_violation';
    end if;
    update public.account a
       set held = a.held + change, closed_until = at
     where a.id = new.payer and a.closed_until < at;
    if not found then
        raise exception 'account % is closed until after %', new.payer, at
            using errcode = 'integrity_constraint_violation';
    end if;
    return null;
end
$$;

create trigger payment_hold
    after insert or update on payment
    for each row execute function payment_hold();

create trigger payment_not_deleted
    before delete on payment for each row execute function reject_change();
create trigger payment_no_truncate
    before truncate on payment for each statement execute function reject_change();

-- What the payment says was captured and refunded is what the ledger moved, in the right direction each time.
create function check_payment(payment_id text) returns void
    language plpgsql set search_path = pg_catalog, public as
$$
declare
    p        public.payment;
    captured numeric;
    refunded numeric;
    wrong    bigint;
begin
    select * into p from public.payment where id = check_payment.payment_id;
    select coalesce(sum(e.amount) filter (where t.kind = 'CAPTURE' and e.amount > 0), 0),
           coalesce(sum(e.amount) filter (where t.kind = 'REFUND' and e.amount > 0), 0),
           count(*) filter (where e.account_id <> case when (t.kind = 'CAPTURE') = (e.amount < 0)
                                                       then p.payer else p.payee end
                               or (t.kind = 'CAPTURE' and t.posted_at <> p.closed_at)
                               or (t.kind = 'REFUND' and t.posted_at <= p.closed_at))
      into captured, refunded, wrong
      from public.ledger_transaction t join public.ledger_entry e on e.transaction_id = t.id
     where t.payment_id = p.id;
    if captured <> p.captured or refunded <> p.refunded or wrong > 0 then
        raise exception 'payment % says captured % and refunded %, the ledger says % and %',
            p.id, p.captured, p.refunded, captured, refunded using errcode = 'integrity_constraint_violation';
    end if;
end
$$;

create function payment_matches_ledger() returns trigger
    language plpgsql set search_path = pg_catalog, public as
$$
begin
    perform public.check_payment(new.id);
    return null;
end
$$;

-- Checked at commit, here after a change of the payment and below after every entry.
create constraint trigger payment_matches_ledger
    after update on payment deferrable initially deferred
    for each row execute function payment_matches_ledger();

grant select on payment to ${app_role};
grant insert (id, payer, payee, currency, amount, reference, authorized_at, expires_at) on payment to ${app_role};
grant update (status, captured, refunded, closed_at) on payment to ${app_role};

-- The story of a payment for people who look into it. Not used for any decision.
create table payment_event (
    id             bigint generated always as identity primary key,
    payment_id     text collate "C" not null references payment (id),
    type           text        not null check (type in ('AUTHORIZED', 'CAPTURED', 'VOIDED', 'EXPIRED', 'REFUNDED')),
    amount         bigint      not null check (amount > 0),
    transaction_id text collate "C" references ledger_transaction (id),
    occurred_at    timestamptz not null,
    -- The payer's balance around the event.
    posted_before  bigint      not null,
    held_before    bigint      not null,
    posted_after   bigint      not null,
    held_after     bigint      not null,
    -- Finds the request that caused the event: both rows are written by the same database transaction.
    xid            xid8        not null default pg_current_xact_id()
);

create index payment_event_payment on payment_event (payment_id, id);
create trigger payment_event_append_only
    before update or delete on payment_event for each row execute function reject_change();
create trigger payment_event_no_truncate
    before truncate on payment_event for each statement execute function reject_change();
grant select on payment_event to ${app_role};
grant insert (payment_id, type, amount, transaction_id, occurred_at, posted_before, held_before, posted_after,
              held_after) on payment_event to ${app_role};

alter table idempotency_record add column xid xid8 not null default pg_current_xact_id();
create index idempotency_record_xid on idempotency_record (xid);

-- As in V3, but captures and refunds cannot be reversed: their payment would no longer match. They are refunded.
-- Their payment is checked as well.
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
    if txn.kind = 'REVERSAL' then
        if (select count(*)
              from public.ledger_entry e
              join public.ledger_entry o on o.account_id = e.account_id and o.amount = -e.amount
              join public.ledger_transaction original on original.id = o.transaction_id
             where e.transaction_id = txn_id and original.id = txn.reverses and original.kind not in ('REVERSAL', 'CAPTURE', 'REFUND')) <> 2 then
            raise exception 'transaction % does not mirror %', txn_id, txn.reverses
                using errcode = 'integrity_constraint_violation';
        end if;
    elsif (debit, credit) is distinct from (case txn.kind when 'DEPOSIT' then 'SYSTEM' else 'CUSTOMER' end,
                                         case txn.kind when 'WITHDRAWAL' then 'SYSTEM' else 'CUSTOMER' end) then
        raise exception 'transaction % is not a valid %: debit %, credit %', txn_id, txn.kind, debit, credit
            using errcode = 'integrity_constraint_violation';
    end if;
    if txn.payment_id is not null then
        perform public.check_payment(txn.payment_id);
    end if;
    return null;
end
$$;

-- As in V2, with one exception: the end of a hold has just closed the payer's account at the time of the capture, and
-- the entry of that capture takes effect at the same moment.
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
     where a.id = new.account_id
       and (a.closed_until < txn.posted_at
            or (a.closed_until = txn.posted_at and txn.kind = 'CAPTURE'
                and exists (select from public.payment p
                             where p.id = txn.payment_id and p.payer = a.id and p.closed_at = txn.posted_at)))
       for update;
    if not found then
        raise exception 'account % is missing or closed until after %', new.account_id, txn.posted_at
            using errcode = 'integrity_constraint_violation';
    end if;

    new.posted_at := txn.posted_at;
    return new;
end
$$;
