#!/usr/bin/env bash
# End-to-end smoke test against a running stack. Exits non-zero on the first failed check.
# Usage: GATEWAY=http://localhost:8080 MERCHANT_SIM=http://localhost:9000 [WEB=http://localhost:8081] scripts/smoke.sh
set -euo pipefail
GW=${GATEWAY:-http://localhost:8080}
MS=${MERCHANT_SIM:-http://localhost:9000}
MS_ADMIN=${MERCHANT_SIM_ADMIN_TOKEN:-merchant-admin-dev}
RUN=$(date +%s)-$RANDOM
pass=0

ok()   { pass=$((pass+1)); echo "  ✔ $*"; }
die()  { echo "  ✘ $*" >&2; exit 1; }
need() { command -v "$1" >/dev/null || die "missing tool: $1"; }
need curl; need jq

# api METHOD PATH [TOKEN] [BODY] [IDEMPOTENCY_KEY] -> prints body; fails on non-2xx
api() {
  local m=$1 p=$2 tok=${3:-} body=${4:-} idem=${5:-} out code
  local args=(-sS -X "$m" "$GW$p" -H 'Content-Type: application/json' -w '\n%{http_code}')
  [[ -n $tok ]]  && args+=(-H "Authorization: Bearer $tok")
  [[ -n $idem ]] && args+=(-H "Idempotency-Key: $idem")
  [[ -n $body ]] && args+=(-d "$body")
  out=$(curl "${args[@]}"); code=${out##*$'\n'}; out=${out%$'\n'*}
  [[ $code == 2* ]] || die "$m $p -> HTTP $code: $out"
  echo "$out"
}
expect() { [[ "$1" == "$2" ]] && ok "$3" || die "$3 (got '$1', want '$2')"; }

echo "== health"
api GET /healthz >/dev/null && ok "gateway healthz"
api GET /readyz  >/dev/null && ok "gateway readyz (all backends reachable)"

echo "== users"
api POST /v1/auth/register "" "{\"email\":\"alice-$RUN@finlab.test\",\"password\":\"alice-password-1\",\"full_name\":\"Alice\"}" >/dev/null
api POST /v1/auth/register "" "{\"email\":\"bob-$RUN@finlab.test\",\"password\":\"bob-password-12\",\"full_name\":\"Bob Merchant\"}" >/dev/null
ALICE=$(api POST /v1/auth/login "" "{\"email\":\"alice-$RUN@finlab.test\",\"password\":\"alice-password-1\"}" | jq -r .data.token)
BOB=$(api POST /v1/auth/login "" "{\"email\":\"bob-$RUN@finlab.test\",\"password\":\"bob-password-12\"}" | jq -r .data.token)
[[ $ALICE != null && $BOB != null ]] && ok "register + login (JWT issued)"

echo "== wallets"
AW=$(api POST /v1/wallets "$ALICE" '{"currency":"USD"}' | jq -r .data.id)
BW=$(api POST /v1/wallets "$BOB" '{"currency":"USD"}' | jq -r .data.id)
bal=$(api POST "/v1/wallets/$AW/deposits" "$ALICE" '{"amount_minor":100000,"reference":"smoke top-up"}' "dep-$RUN" | jq -r .data.wallet.balance_minor)
expect "$bal" 100000 "deposit 1000.00 USD"

echo "== transfers"
t='{"from_wallet_id":"'$AW'","to_wallet_id":"'$BW'","amount_minor":2500,"currency":"USD","note":"lunch"}'
P1=$(api POST /v1/transfers "$ALICE" "$t" "tr-$RUN")
expect "$(jq -r .data.status <<<"$P1")" COMPLETED "transfer completed"
P1b=$(api POST /v1/transfers "$ALICE" "$t" "tr-$RUN")
expect "$(jq -r .data.id <<<"$P1b")" "$(jq -r .data.id <<<"$P1")" "idempotent replay returns same payment"
expect "$(api GET "/v1/wallets/$AW" "$ALICE" | jq -r .data.balance_minor)" 97500 "money moved exactly once"
big='{"from_wallet_id":"'$AW'","to_wallet_id":"'$BW'","amount_minor":90000000,"currency":"USD"}'
expect "$(api POST /v1/transfers "$ALICE" "$big" "big-$RUN" | jq -r .data.status)" REJECTED "fraud-svc blocks huge transfer"
over='{"from_wallet_id":"'$AW'","to_wallet_id":"'$BW'","amount_minor":500000,"currency":"USD"}'
expect "$(api POST /v1/transfers "$ALICE" "$over" "over-$RUN" | jq -r .data.failure_reason)" insufficient_funds "insufficient funds rejected"

echo "== merchant + webhooks"
M=$(api POST /v1/merchants "$BOB" '{"name":"Bob Coffee","webhook_url":"http://merchant-sim:9000/webhooks","currency":"USD"}')
MID=$(jq -r .data.merchant.id <<<"$M"); SECRET=$(jq -r .data.webhook_secret <<<"$M")
curl -fsS -X PUT "$MS/config" -H "X-Admin-Token: $MS_ADMIN" -H 'Content-Type: application/json' -d "{\"secret\":\"$SECRET\"}" >/dev/null
ok "merchant created, merchant-sim secret configured"
PAY=$(api POST /v1/merchant-payments "$ALICE" '{"from_wallet_id":"'$AW'","merchant_id":"'$MID'","amount_minor":1500,"currency":"USD"}' "mp-$RUN")
PID=$(jq -r .data.id <<<"$PAY")
expect "$(jq -r .data.status <<<"$PAY")" COMPLETED "merchant payment completed"
for _ in $(seq 1 30); do
  curl -fsS "$MS/events" | jq -e --arg p "$PID" '.data[] | select(.event.data.id==$p)' >/dev/null && break; sleep 1
done
curl -fsS "$MS/events" | jq -e --arg p "$PID" '.data[] | select(.event.data.id==$p)' >/dev/null && ok "signed webhook received + verified by merchant-sim" || die "webhook not received"
expect "$(api GET "/v1/merchants/$MID/deliveries" "$BOB" | jq -r '.data[0].status')" DELIVERED "notify-svc recorded delivery"
expect "$(api POST "/v1/payments/$PID/refund" "$BOB" "" "rf-$RUN" | jq -r .data.status)" REFUNDED "merchant refund"

echo "== reads"
for _ in $(seq 1 10); do
  n=$(api GET "/v1/wallets/$AW/entries?limit=50" "$ALICE" | jq '.data | length'); [[ $n -ge 4 ]] && break; sleep 1
done
[[ $n -ge 4 ]] && ok "ledger entries served from read replica ($n entries)" || die "replica entries=$n"
q='{"query":"{ me { email } wallets { id balance_minor } payments(limit: 10) { id status } }"}'
gq=$(api POST /graphql "$ALICE" "$q")
expect "$(jq -r '.data.wallets[0].balance_minor' <<<"$gq")" 97500 "GraphQL query (balance after pay + refund)"

if [[ -n ${WEB:-} ]]; then
  echo "== web"
  curl -fsS "$WEB/" | grep -q "<title>FinLab" && ok "web app served"
  expect "$(curl -fsS "$WEB/v1/me" -H "Authorization: Bearer $ALICE" | jq -r .data.email)" "alice-$RUN@finlab.test" "web proxies /v1 to the gateway"
fi

echo "== all $pass checks passed"
