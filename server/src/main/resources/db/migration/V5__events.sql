-- Events wait here until Kafka has them. Written by the same database transaction as the change they describe.
create table outbox_event (
    seq             bigint generated always as identity primary key,
    id              text collate "C" not null unique check (id ~ '^evt_[0-9A-Z]{16}$'),
    type            text        not null,
    -- Events with the same key keep their order.
    key             text        not null,
    payload         text        not null,
    xid             xid8        not null default pg_current_xact_id(),
    created_at      timestamptz not null default clock_timestamp(),
    published_at    timestamptz,
    kafka_partition integer,
    kafka_offset    bigint,
    check ((published_at is null) = (kafka_partition is null) and (published_at is null) = (kafka_offset is null))
);

create index outbox_event_waiting on outbox_event (seq) where published_at is null;
create index outbox_event_published on outbox_event (published_at) where published_at is not null;
create index outbox_event_xid on outbox_event (xid);

create function outbox_event_guard() returns trigger
    language plpgsql as
$$
begin
    if old.published_at is null and tg_op = 'DELETE' then
        raise exception 'event % is not published yet', old.id using errcode = 'integrity_constraint_violation';
    end if;
    if old.published_at is not null and tg_op = 'UPDATE' then
        raise exception 'event % is already published', old.id using errcode = 'integrity_constraint_violation';
    end if;
    return case tg_op when 'DELETE' then old else new end;
end
$$;

create trigger outbox_event_guard
    before update or delete on outbox_event for each row execute function outbox_event_guard();

grant select, delete on outbox_event to ${app_role};
grant insert (id, type, key, payload) on outbox_event to ${app_role};
grant update (published_at, kafka_partition, kafka_offset) on outbox_event to ${app_role};

-- What a consumer has already applied, written in the same transaction as the effect.
create table processed_event (
    consumer     text        not null,
    event_id     text collate "C" not null,
    processed_at timestamptz not null default clock_timestamp(),
    primary key (consumer, event_id)
);

create index processed_event_processed_at on processed_event (processed_at);
grant select, insert, delete on processed_event to ${app_role};

-- A read model built from the events alone: what went in and out of each customer account per UTC day.
create table daily_activity (
    account_id text collate "C" not null,
    day        date        not null,
    currency   char(3)     not null,
    credits    numeric     not null,
    debits     numeric     not null,
    entries    bigint      not null,
    primary key (account_id, day)
);

grant select, insert, update on daily_activity to ${app_role};
