alter table ledger_transaction drop constraint ledger_transaction_kind;
alter table ledger_transaction
    add constraint ledger_transaction_kind check (kind in ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER', 'REVERSAL')),
    -- Unique: a transaction is reversed at most once, whatever the application does.
    add column reverses text collate "C" constraint ledger_transaction_reversed_once unique,
    add foreign key (reverses, currency) references ledger_transaction (id, currency),
    add constraint ledger_transaction_reversal check ((kind = 'REVERSAL') = (reverses is not null));

grant insert (reverses) on ledger_transaction to ${app_role};

-- As in V2, and a reversal must have the entries of the original with the opposite sign.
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
             where e.transaction_id = txn_id and original.id = txn.reverses and original.kind <> 'REVERSAL') <> 2 then
            raise exception 'transaction % does not mirror %', txn_id, txn.reverses
                using errcode = 'integrity_constraint_violation';
        end if;
    elsif (debit, credit) is distinct from (case txn.kind when 'DEPOSIT' then 'SYSTEM' else 'CUSTOMER' end,
                                         case txn.kind when 'WITHDRAWAL' then 'SYSTEM' else 'CUSTOMER' end) then
        raise exception 'transaction % is not a valid %: debit %, credit %', txn_id, txn.kind, debit, credit
            using errcode = 'integrity_constraint_violation';
    end if;
    return null;
end
$$;

-- One row per idempotency key and client, written in the same database transaction as the effect of the request.
create table idempotency_record (
    client           text        not null,
    key              text        not null check (length(key) between 1 and 100),
    operation        text        not null,
    request_hash     text        not null check (request_hash ~ '^[0-9a-f]{64}$'),
    -- Null only inside the transaction that is still working on the request; no other transaction can see that.
    status           smallint,
    location         text,
    body             text,
    received_count   integer     not null default 1,
    created_at       timestamptz not null default clock_timestamp(),
    last_received_at timestamptz not null default clock_timestamp(),
    primary key (client, key)
);

create index idempotency_record_created_at on idempotency_record (created_at);

-- Losing or changing a record would let a repeated request move money again.
create function idempotency_record_guard() returns trigger
    language plpgsql as
$$
begin
    if tg_op = 'DELETE' then
        if old.created_at > clock_timestamp() - interval '1 day' then
            raise exception 'idempotency records are kept for at least a day'
                using errcode = 'integrity_constraint_violation';
        end if;
        return old;
    end if;
    if old.status is not null
            and (old.status, old.location, old.body) is distinct from (new.status, new.location, new.body) then
        raise exception 'a stored response cannot be changed' using errcode = 'integrity_constraint_violation';
    end if;
    return new;
end
$$;

create trigger idempotency_record_guard
    before update or delete on idempotency_record
    for each row execute function idempotency_record_guard();

grant select, delete on idempotency_record to ${app_role};
grant insert (client, key, operation, request_hash) on idempotency_record to ${app_role};
grant update (status, location, body, received_count, last_received_at) on idempotency_record to ${app_role};
