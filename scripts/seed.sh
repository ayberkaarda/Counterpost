#!/bin/sh
# Creates sample data through the public API. Every request has a fixed key, so running it again changes nothing.
# Safe to repeat after a failure: it continues where it stopped.
set -euo pipefail

token() {
  curl -sSf "$AUTH/realms/counterpost/protocol/openid-connect/token" \
    -d grant_type=client_credentials -d client_id=demo-service -d client_secret=demo-service-secret |
    sed 's/.*"access_token":"\([^"]*\)".*/\1/'
}
TOKEN=$(token)

post() { # key, path, body, [content type]
  curl -sSf --retry 5 -X POST "$API$2" -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: seed-$1" \
    -H "Content-Type: ${4:-application/json}" --data-binary "$3" || { echo "Failed: $2 $3" >&2; exit 1; }
}
id() { sed 's/^{"id":"\([^"]*\)".*/\1/'; }

open() { post "open-$1" /v1/accounts "{\"id\":\"$1\",\"currency\":\"$2\",\"name\":\"$3\"}" > /dev/null; }
deposit() { post "$1" /v1/deposits "{\"accountId\":\"$2\",\"amount\":$3,\"currency\":\"$4\",\"reference\":\"$5\"}" | id; }
withdraw() { post "$1" /v1/withdrawals "{\"accountId\":\"$2\",\"amount\":$3,\"currency\":\"$4\",\"reference\":\"$5\"}" | id; }
transfer() { post "$1" /v1/transfers "{\"fromAccountId\":\"$2\",\"toAccountId\":\"$3\",\"amount\":$4,\"currency\":\"EUR\",\"reference\":\"$5\"}" | id; }
authorize() { post "$1" /v1/payments "{\"payerAccountId\":\"$2\",\"payeeAccountId\":\"$3\",\"amount\":$4,\"currency\":\"EUR\",\"validForSeconds\":$5,\"reference\":\"$6\"}" | id; }

# The reconciliation is the last step, so its presence means that everything is there.
runs=$(curl -sSf -H "Authorization: Bearer $TOKEN" "$API/v1/reconciliations?limit=1")
case "$runs" in *'"id":"rec_'*)
  echo "Sample data is already there."
  exit 0
  ;;
esac

# Never adds sample data to a ledger that somebody uses. The sample accounts themselves may be there from a run that failed.
# Two pages, because the system accounts could fill the first one.
accounts=$(for after in "" SYS-ZZZZ; do
  curl -sSf -H "Authorization: Bearer $TOKEN" "$API/v1/accounts?limit=200&cursor=$after"
done)
others=$(printf '%s' "$accounts" | sed 's/{"id":/\n&/g' |
  sed -n 's/^{"id":"\([^"]*\)".*"name":"\([^"]*\)".*/\1 \2/p' | grep -v '^SYS-' |
  grep -vxE 'CUST-0291 Nora Lindqvist|CUST-0417 Tomas Vrba|CUST-0588 Ines Carvalho|CUST-2203 Fern Street Bakery|CUST-2310 Harbour Bikes|CUST-3102 Maya Whitfield|CUST-3377 Kenji Morita' || true)
if [ -n "$others" ]; then
  echo "The ledger is in use, no sample data added."
  exit 0
fi

open CUST-0291 EUR "Nora Lindqvist"
open CUST-0417 EUR "Tomas Vrba"
open CUST-0588 EUR "Ines Carvalho"
open CUST-2203 EUR "Fern Street Bakery"
open CUST-2310 EUR "Harbour Bikes"
open CUST-3102 USD "Maya Whitfield"
open CUST-3377 JPY "Kenji Morita"

d1=$(deposit d1 CUST-0417 120430 EUR "Opening balance")
d2=$(deposit d2 CUST-0417 50000 EUR "Bank transfer")
t1=$(transfer t1 CUST-0417 CUST-0588 8500 "Concert tickets")
d7=$(deposit d7 CUST-0588 40000 EUR "Bank transfer")
d3=$(deposit d3 CUST-0291 64000 EUR "Bank transfer")
d4=$(deposit d4 CUST-2203 210000 EUR "Opening balance")
d5=$(deposit d5 CUST-2310 98000 EUR "Opening balance")

p1=$(authorize p1 CUST-0417 CUST-2310 6490 604800 "Brake pads")
post p1-capture "/v1/payments/$p1/captures" '{}' > /dev/null
w1=$(withdraw w1 CUST-0417 30000 EUR "Cash out")
p2=$(authorize p2 CUST-0417 CUST-2203 18000 604800 "Birthday order")
d6=$(deposit d6 CUST-0417 25000 EUR "Bank transfer")

# The answer to the first capture got lost, so the shop sent it again. The timeline shows it was received twice.
post p2-capture "/v1/payments/$p2/captures" '{"amount":14250}' > /dev/null
post p2-capture "/v1/payments/$p2/captures" '{"amount":14250}' > /dev/null
transfer t2 CUST-0291 CUST-0417 12000 "Shared rent" > /dev/null
post p2-refund "/v1/payments/$p2/refunds" '{"amount":3000,"reference":"One cake missing"}' > /dev/null
post t1-reversal "/v1/transactions/$t1/reversals" '{"reference":"Sent to the wrong person"}' > /dev/null

p3=$(authorize p3 CUST-0291 CUST-2203 4200 604800 "Cancelled order")
post p3-void "/v1/payments/$p3/void" '{}' > /dev/null
authorize p4 CUST-0588 CUST-2310 100 60 "Expires after a minute" > /dev/null
withdraw w2 CUST-0291 7500 EUR "Cash out" > /dev/null

# Holds that wait for a decision.
authorize h1 CUST-0417 CUST-2203 9500 28800 "Bread for the weekend" > /dev/null
authorize h2 CUST-0417 CUST-2310 21000 604800 "Bike service" > /dev/null
authorize h3 CUST-0417 CUST-2203 3640 604800 "Cake" > /dev/null

u1=$(deposit u1 CUST-3102 480000 USD "Payroll")
j1=$(deposit j1 CUST-3377 125000 JPY "Bank transfer")

# A settlement file with three mistakes: a wrong amount, a missing line and a line that the ledger does not know.
today=$(date -u +%Y-%m-%d)
file="line_id,transaction_id,amount,currency
STL-0001,$d1,120430,EUR
STL-0002,$d2,50000,EUR
STL-0003,$d3,64000,EUR
STL-0004,$d4,210000,EUR
STL-0005,$d5,98000,EUR
STL-0006,$w1,-30000,EUR
STL-0007,$d6,20500,EUR
STL-0008,$d7,40000,EUR
STL-0009,$u1,480000,USD
STL-0010,$j1,125000,JPY
STL-0171,txn_UNKNOWN,1820,EUR
"
post "reconciliation-$today" "/v1/reconciliations?date=$today" "$file" text/csv > /dev/null
echo "Sample data created."
