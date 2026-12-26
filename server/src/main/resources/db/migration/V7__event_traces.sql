-- The trace of the request that caused an event (W3C traceparent), so that it continues in the consumers.
alter table outbox_event add column traceparent text;
grant insert (traceparent) on outbox_event to ${app_role};
