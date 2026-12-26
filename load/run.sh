#!/usr/bin/env bash
# Runs the load scenarios against the local Compose stack and then checks the ledger.
#   load/run.sh [repetitions]      DURATION=20s VUS=64 SCENARIOS="deposits" load/run.sh
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1
project=$(docker compose config --format json | sed -n 's/^  "name": "\(.*\)",$/\1/p')
psql() { docker compose exec -T postgres psql -U postgres -d counterpost -At -c "$1"; }

echo "| Scenario | Clients | Requests/s | p50 ms | p95 ms | p99 ms | Failed |"
echo "|---|---:|---:|---:|---:|---:|---:|"
for scenario in ${SCENARIOS:-transfers deposits transfers-two-accounts payments repeats}; do
  for _ in $(seq "${1:-1}"); do
    docker run --rm -i --network "${project}_default" -v "$(pwd -W 2> /dev/null || pwd)/load:/load:ro" \
      -e API=http://server:8080 -e AUTH=http://keycloak:8080 -e SCENARIO="$scenario" -e RUN="$(date +%s)" \
      -e DURATION="${DURATION:-20s}" -e VUS="${VUS:-64}" grafana/k6:2.4.0 run --quiet /load/ledger.js
  done
done

echo
waiting=$(psql "select count(*) from outbox_event where published_at is null")
start=$(date +%s)
while [ "$(psql "select count(*) from outbox_event where published_at is null")" != 0 ]; do sleep 1; done
echo "Events waiting right after the last run: $waiting, all published after $(($(date +%s) - start)) s"
must_be_zero() { # name, query
  local value
  value=$(psql "$2")
  echo "$1: $value"
  [ "$value" = 0 ] || { echo "The ledger is broken."; exit 1; }
}
must_be_zero "Sum of all accounts" "select sum(posted) from account"
must_be_zero "Overdrawn customers" "select count(*) from account where type = 'CUSTOMER' and posted < held"
must_be_zero "Accounts that differ from their entries" \
  "select count(*) from account a left join (select account_id, sum(amount) s from ledger_entry group by 1) e
     on e.account_id = a.id where a.posted <> coalesce(e.s, 0)"
echo "Transactions in the ledger: $(psql "select count(*) from ledger_transaction")"
