#!/bin/sh
# Runs once on an empty data volume. Creates the schema owner (migrations) and the runtime role (the service).
set -eu
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
  -v owner_password="$COUNTERPOST_DB_OWNER_PASSWORD" -v app_password="$COUNTERPOST_DB_APP_PASSWORD" -v db="$POSTGRES_DB" <<'SQL'
create role counterpost_owner login password :'owner_password';
create role counterpost_app login password :'app_password';
revoke all on database :"db" from public;
grant connect on database :"db" to counterpost_owner, counterpost_app;
alter schema public owner to counterpost_owner;
revoke create on schema public from public;
grant usage on schema public to counterpost_app;
SQL
