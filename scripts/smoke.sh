#!/usr/bin/env bash
# Checks a running stack from the outside: opens an account, moves money and reads it back.
set -euo pipefail
base="${COUNTERPOST_URL:-http://localhost:${COUNTERPOST_PORT:-8080}}"
calls=0
token=$("$(dirname "$0")/token.sh")
account="SMOKE-$(date +%s)"

call() { # expected status, method, path, [body]
  local status
  calls=$((calls + 1))
  status=$(curl -sS -o /tmp/smoke-body -w '%{http_code}' -X "$2" "$base$3" -H 'Content-Type: application/json' \
    -H "Authorization: Bearer $token" \
    -H "Idempotency-Key: ${key:-$account-$calls}" ${4:+-d "$4"})
  if [ "$status" != "$1" ]; then
    echo "FAIL $2 $3: expected $1, got $status"; cat /tmp/smoke-body; echo; exit 1
  fi
  echo "ok   $1 $2 $3"
}

call 200 GET /openapi
status=$(curl -sS -o /dev/null -w '%{http_code}' "$base/v1/accounts")
[ "$status" = 401 ] || { echo "FAIL request without a token: expected 401, got $status"; exit 1; }
echo "ok   401 without a token"
call 201 POST /v1/accounts "{\"id\":\"$account\",\"currency\":\"EUR\",\"name\":\"Smoke test\"}"
call 201 POST /v1/deposits "{\"accountId\":\"$account\",\"amount\":25000,\"currency\":\"EUR\"}"
call 422 POST /v1/withdrawals "{\"accountId\":\"$account\",\"amount\":25001,\"currency\":\"EUR\"}"
call 201 POST /v1/withdrawals "{\"accountId\":\"$account\",\"amount\":10000,\"currency\":\"EUR\"}"
call 200 GET "/v1/accounts/$account"
grep -q '"available":15000' /tmp/smoke-body || { echo "FAIL wrong balance"; cat /tmp/smoke-body; exit 1; }
echo "ok   balance is 150.00"

call 201 POST /v1/accounts "{\"id\":\"$account-B\",\"currency\":\"EUR\",\"name\":\"Smoke test\"}"
transfer="{\"fromAccountId\":\"$account\",\"toAccountId\":\"$account-B\",\"amount\":5000,\"currency\":\"EUR\"}"
key="$account-same" call 201 POST /v1/transfers "$transfer"
key="$account-same" call 201 POST /v1/transfers "$transfer"
call 200 GET "/v1/accounts/$account"
grep -q '"available":10000' /tmp/smoke-body || { echo "FAIL sent twice, moved twice"; cat /tmp/smoke-body; exit 1; }
echo "ok   sent twice, moved once"

call 201 POST /v1/payments "{\"payerAccountId\":\"$account\",\"payeeAccountId\":\"$account-B\",\"amount\":4000,\"currency\":\"EUR\"}"
payment=$(grep -o 'pay_[0-9A-Z]*' /tmp/smoke-body | head -1)
call 201 POST "/v1/payments/$payment/captures" '{"amount":3000}'
for _ in $(seq 30); do
  curl -sS -H "Authorization: Bearer $token" "$base/v1/payments/$payment/timeline" -o /tmp/smoke-body
  [ "$(grep -o '"offset":[0-9]' /tmp/smoke-body | wc -l)" = 3 ] && published=yes && break
  sleep 1
done
[ "${published:-no}" = yes ] || { echo "FAIL events not published"; cat /tmp/smoke-body; exit 1; }
echo "ok   the three events of the payment are in Kafka"
