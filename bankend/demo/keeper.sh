#!/usr/bin/env bash
# Makes the made-up people of the demo, and repairs them after a visitor. It uses only the normal API, with the two super admins.
#   Every 5 minutes: enough money, a payout, a risk alert, a support ticket and identity papers for staff to decide on, and open accounts.
# Everybody shares these logins, so nothing here is private.
set -uo pipefail

API=${API:-http://api-gateway:8080/api/v1}
INBOX=${INBOX:-http://notification-service:8086/demo/inbox}
DOMAIN=demo.elipay.example
PIN=1234
FULL=850000.00
LOW=300000
OPEN_AGAIN_AFTER=${OPEN_AGAIN_AFTER:-1200}   # a visitor has this long to try the unblock pages
declare -A BLOCKED_SINCE
declare -A PIN_SET_AT

log() { echo "$(date -u +%H:%M:%S) $*"; }

# api METHOD PATH TOKEN [JSON] [IDEMPOTENCY-KEY] -> the body. It tries again when the gateway asks to slow down.
api() {
  local args=(-s -m 30 -w $'\n%{http_code}' -X "$1" "$API$2") out code
  [[ -n "${3:-}" ]] && args+=(-H "Authorization: Bearer $3")
  [[ -n "${4:-}" ]] && args+=(-H 'Content-Type: application/json' -d "$4")
  [[ -n "${5:-}" ]] && args+=(-H "Idempotency-Key: $5")
  for _ in 1 2 3 4 5 6; do
    out=$(curl "${args[@]}"); code=${out##*$'\n'}
    [[ "$code" == 429 ]] || break
    sleep 2
  done
  printf '%s' "${out%$'\n'*}"
  [[ "$code" == 2* ]]
}

login() { api POST /auth/login "" "$(jq -nc --arg e "$1" --arg p "$2" '{email:$e,password:$p}')" | jq -r '.accessToken // empty'; }
inbox() { curl -s -m 10 -G "$INBOX" --data-urlencode "to=$1"; }
once() { echo "demo-$1-$(date +%s)-$RANDOM"; }

# person NAME LOGIN -> registers and verifies the person if they cannot sign in yet
person() {
  local email="$2@$DOMAIN" code
  [[ -n "$(login "$email" "$DEMO_PASSWORD")" ]] && return 0
  api POST /auth/register "" "$(jq -nc --arg n "$1" --arg e "$email" --arg p "$DEMO_PASSWORD" '{fullName:$n,email:$e,password:$p}')" >/dev/null \
    || api POST /auth/resend-verification "" "$(jq -nc --arg e "$email" '{email:$e}')" >/dev/null
  for _ in $(seq 30); do
    code=$(inbox "$email" | jq -r '.[].text' | grep -oE 'confirmation code is [0-9]{6}' | head -1 | grep -oE '[0-9]{6}' || true)
    [[ -n "$code" ]] && api POST /auth/verify-email "" "$(jq -nc --arg e "$email" --arg c "$code" '{email:$e,code:$c}')" >/dev/null && { log "made $email"; return 0; }
    sleep 2
  done
  log "could not verify $email"; return 1
}

# staff NAME LOGIN ROLE -> one super admin asks for the role, the other one approves
staff() {
  person "$1" "$2" || return 1
  local email="$2@$DOMAIN" user request
  user=$(api GET /users "$ADMIN_1" | jq -c --arg e "$email" '.[] | select(.email == $e)')
  [[ "$(jq -r .role <<<"$user")" == "$3" ]] && return 0
  request=$(api PATCH "/users/$(jq -r .id <<<"$user")" "$ADMIN_1" "{\"role\":\"$3\"}" | jq -r '.id // empty')
  api POST "/users/access-requests/$request/approve" "$ADMIN_2" >/dev/null && log "$email is $3"
}

account_of() { api GET /accounts/me "$1" | jq -c 'if type == "array" then .[0] // empty else empty end'; }

# customer NAME LOGIN PHONE -> makes the account and keeps enough money in it
customer() {
  person "$1" "$2" || return 1
  local token account number balance request
  token=$(login "$2@$DOMAIN" "$DEMO_PASSWORD")
  account=$(account_of "$token")
  if [[ -z "$account" ]]; then
    api POST /accounts/create "$token" "$(jq -nc --arg n "$1" --arg p "$3" \
      '{accountHolderName:$n,phone:$p,accountType:"SAVINGS",initialDeposit:"0.00"}')" >/dev/null
    account=$(account_of "$token")
  fi
  number=$(jq -r .accountNumber <<<"$account"); balance=$(jq -r '.balance | tostring | split(".")[0]' <<<"$account")
  if [[ "$(jq -r .status <<<"$account")" == ACTIVE ]] && ((balance < LOW)); then
    request=$(api PUT "/admin/accounts/$number/credit?amount=$FULL&reason=Demo%20money" "$ADMIN_1" "" "$(once money)" | jq -r '.id // empty')
    api POST "/admin/adjustments/$request/approve" "$ADMIN_2" >/dev/null && log "$2 got demo money"
  fi
}

# pin LOGIN -> sets the PIN. This also ends the lock that wrong PINs of a visitor caused.
pin() {
  local email="$1@$DOMAIN" token code
  token=$(login "$email" "$DEMO_PASSWORD")
  api POST /wallet/pin/otp "$token" >/dev/null || return 1
  for _ in $(seq 15); do
    sleep 1
    code=$(inbox "$email" | jq -r '[.[] | select(.text | test("PIN"))][0].text // ""' | grep -oE '\b[0-9]{6}\b' | head -1)
    [[ -n "$code" ]] || continue
    api PUT /wallet/pin "$token" "$(jq -nc --arg c "$code" --arg p "$DEMO_PASSWORD" --arg n "$PIN" '{code:$c,password:$p,pin:$n}')" >/dev/null \
      && { log "set the PIN of $1"; return 0; }
  done
  log "could not set the PIN of $1"; return 1
}

# unlock_pin LOGIN -> sets the PIN once at the start, and again only after wrong PINs of a visitor locked it. Each time the owner gets a
# message, so it must not happen without a reason.
unlock_pin() {
  local since=${PIN_SET_AT[$1]:-0} owner
  if ((since > 0)); then
    owner=$(account_of "$(login "$1@$DOMAIN" "$DEMO_PASSWORD")" | jq -r .ownerId)
    api GET "/admin/audit?limit=200" "$ADMIN_1" | jq -e --arg o "$owner" --argjson t "$since" '.entries | any(.action == "PIN_LOCKED"
      and .entityId == $o and (.occurredAt | sub("\\.[0-9]+"; "") | fromdateiso8601) >= $t)' >/dev/null || return 0
  fi
  pin "$1" && PIN_SET_AT[$1]=$(date +%s)
}

# transfer TOKEN FROM TO AMOUNT NOTE -> the id
transfer() {
  api POST /transactions "$1" "$(jq -nc --arg f "$2" --arg t "$3" --arg a "$4" --arg d "$5" --arg p "$PIN" \
    '{senderAccountNumber:$f,receiverAccountNumber:$t,amount:$a,type:"TRANSFER",description:$d,pin:$p}')" "$(once transfer)" | jq -r '.id // empty'
}

number_of() { account_of "$(login "$1@$DOMAIN" "$DEMO_PASSWORD")" | jq -r .accountNumber; }

# The history of the shared customer is not empty for the first visitor.
first_transfers() {
  local token from item
  token=$(login "ada@$DOMAIN" "$DEMO_PASSWORD"); from=$(number_of ada)
  [[ "$(api GET "/transactions/account/$from" "$token" | jq length)" == 0 ]] || return 0
  for item in "12500.00:Groceries" "8000.00:Data and airtime" "15000.00:Electricity" "20000.00:School books"; do
    transfer "$token" "$from" "$BOLA" "${item%%:*}" "${item##*:}" >/dev/null; sleep 5
  done
  transfer "$(login "bola@$DOMAIN" "$DEMO_PASSWORD")" "$BOLA" "$from" "30000.00" "Thank you" >/dev/null
  log "made the first transfers"
}

# Is there no open alert of Chidi? The alerts of real people do not count, because demo staff cannot decide on them.
no_demo_alert() {
  api GET '/transactions/risk-alerts?reviewed=false&limit=200' "$ADMIN_1" \
    | jq -e --arg n "$(number_of chidi)" 'map(select(.senderAccountNumber == $n)) | length == 0' >/dev/null
}

# Chidi sends almost all his money and types three wrong codes. So the risk analyst has an alert, and a blocked account.
risk_alert() {
  local account token id amount
  no_demo_alert || return 0
  token=$(login "chidi@$DOMAIN" "$DEMO_PASSWORD"); account=$(account_of "$token")
  [[ "$(jq -r .status <<<"$account")" == ACTIVE ]] || return 0
  amount=$(jq -r '((.balance | tonumber) * 0.95 | floor | tostring) + ".00"' <<<"$account")
  id=$(transfer "$token" "$(jq -r .accountNumber <<<"$account")" "$BOLA" "$amount" "Car deposit")
  [[ -n "$id" ]] || return 1
  for _ in $(seq 30); do
    [[ "$(api GET "/transactions/$id" "$token" | jq -r .status)" == PENDING_VERIFICATION ]] && break
    sleep 1
  done
  for _ in 1 2 3; do api POST "/transactions/$id/verify" "$token" '{"otp":"000000"}' >/dev/null; done
  log "made a risk alert"
}

# Bola withdraws 100,000, so the treasury has a payout to decide on. The daily limit allows it once a day.
waiting_payout() {
  local token ref
  api GET '/admin/payouts?state=PENDING_APPROVAL&limit=200' "$ADMIN_1" \
    | jq -e --arg n "$BOLA" 'map(select(.accountNumber == $n)) | length == 0' >/dev/null || return 0
  token=$(login "bola@$DOMAIN" "$DEMO_PASSWORD")
  ref=$(api POST /transfers/name-enquiry "$token" '{"bankCode":"001","accountNumber":"0123456712"}' | jq -r '.nameEnquiryRef // empty')
  [[ -n "$ref" ]] || return 0
  api POST /transactions "$token" "$(jq -nc --arg f "$BOLA" --arg r "$ref" --arg p "$PIN" \
    '{senderAccountNumber:$f,receiverAccountNumber:"0123456712",bankCode:"001",nameEnquiryRef:$r,amount:"100000.00",type:"TRANSFER",description:"Shop rent",pin:$p}')" \
    "$(once payout)" >/dev/null && log "made a payout that waits for approval"
}

# open_again LOGIN -> a blocked account opens after a while, with the same two-person rule that staff use
open_again() {
  local account number request now
  account=$(account_of "$(login "$1@$DOMAIN" "$DEMO_PASSWORD")"); now=$(date +%s)
  if [[ "$(jq -r .status <<<"$account")" != BLOCKED ]]; then unset "BLOCKED_SINCE[$1]"; return 0; fi
  : "${BLOCKED_SINCE[$1]:=$now}"
  ((now - BLOCKED_SINCE[$1] >= OPEN_AGAIN_AFTER)) || return 0
  number=$(jq -r .accountNumber <<<"$account")
  request=$(api GET '/accounts/unblock-requests?status=PENDING' "$ADMIN_1" | jq -r --arg n "$number" '.[] | select(.accountNumber == $n) | .id')
  [[ -n "$request" ]] || request=$(api POST "/accounts/unblock-requests?accountNumber=$number&reason=Demo%20repair" "$ADMIN_1" | jq -r '.id // empty')
  api POST "/accounts/unblock-requests/$request/approve" "$ADMIN_2" >/dev/null \
    || api POST "/accounts/unblock-requests/$request/approve" "$ADMIN_1" >/dev/null
  unset "BLOCKED_SINCE[$1]"; log "opened the account of $1 again"
}

# Everybody sees the saved beneficiaries of these logins, so what a visitor saves is removed after an hour.
forget_beneficiaries() {
  local token id
  token=$(login "$1@$DOMAIN" "$DEMO_PASSWORD")
  for id in $(api GET /transfers/beneficiaries "$token" \
      | jq -r '.[] | select((.createdAt | sub("\\.[0-9]+"; "") | fromdateiso8601) < (now - 3600)) | .id'); do
    api DELETE "/transfers/beneficiaries/$id" "$token" >/dev/null
  done
}

# Customers of the demo wait for an answer, so the support login has work. A shared login must not reach the limit of open tickets,
# because of the visitors, so its old tickets are closed.
waiting_ticket() {
  local login token id
  for login in ada bola chidi; do
    token=$(login "$login@$DOMAIN" "$DEMO_PASSWORD")
    for id in $(api GET /support/tickets "$token" \
        | jq -r '.[] | select(.status == "ANSWERED" and (.updatedAt | sub("\\.[0-9]+"; "") | fromdateiso8601) < (now - 3600)) | .id'); do
      api POST "/support/tickets/$id/close" "$token" >/dev/null
    done
  done
  api GET '/support/admin/tickets?status=WAITING' "$ADMIN_1" | jq -e --arg d "@$DOMAIN" 'any(.customerEmail | endswith($d)) | not' >/dev/null || return 0
  token=$(login "bola@$DOMAIN" "$DEMO_PASSWORD")
  if api POST /support/tickets "$token" "$(jq -nc '{category:"WITHDRAWAL",subject:"When will my withdrawal arrive?",
    message:"Hello, I sent 100,000 naira to my other bank for my shop rent. It still says that it waits for approval. How long does it take?"}')" >/dev/null; then
    log "made a support ticket"
  else   # too many open tickets, so Bola asks again in the last one
    id=$(api GET /support/tickets "$token" | jq -r '.[0].id // empty')
    api POST "/support/tickets/$id/messages" "$token" '{"message":"Thank you. Is there any news about it?"}' >/dev/null
  fi
}

# The compliance officer always has an application to decide on, with a sample card and a drawn face. One new person in 20 minutes at most.
waiting_papers() {
  local login token third
  api GET /accounts/verification/admin/reviews "$ADMIN_1" | jq -e --arg d "@$DOMAIN" 'any(.email | endswith($d)) | not' >/dev/null || return 0
  third=$(($(date +%s) / 1200)); login="applicant-$third"
  local names=("Ngozi Bello" "Emeka Sule" "Aisha Okoro" "Tunde Musa" "Ifeoma Lawal" "Yusuf Nwosu" "Kemi Danjuma" "Obinna Adeyemi")
  customer "${names[$((third % ${#names[@]}))]}" "$login" "080$(printf %08d $((third % 100000000)))" || return 1
  token=$(login "$login@$DOMAIN" "$DEMO_PASSWORD")
  jq -nc --rawfile i <(base64 -w0 /sample-card.png) --rawfile v <(base64 -w0 /sample-face.webm) \
    '{documentType:"NIN_SLIP",documentImage:$i,faceVideo:$v,consentGranted:true}' > /tmp/papers.json
  api POST /accounts/verification/identity "$token" @/tmp/papers.json | jq -e '.identityStatus == "PENDING_REVIEW"' >/dev/null && log "$login sent sample papers"
}

round() {
  ADMIN_1=$(login "$ADMIN_EMAIL" "$ADMIN_PASSWORD"); ADMIN_2=$(login "$SECOND_ADMIN_EMAIL" "$SECOND_ADMIN_PASSWORD")
  [[ -n "$ADMIN_1" && -n "$ADMIN_2" ]] || { log "the super admins cannot sign in yet"; return 1; }
  staff "Risk Analyst" risk ROLE_RISK_ANALYST && staff "Compliance Officer" compliance ROLE_COMPLIANCE_OFFICER \
    && staff "Treasury Approver" treasury ROLE_TREASURY_APPROVER && staff "Finance Officer" finance ROLE_FINANCE_RECON_ADMIN \
    && staff "Support Agent" support ROLE_CUSTOMER_SUPPORT && staff "Auditor" auditor ROLE_AUDITOR || return 1
  open_again ada; open_again bola
  # When staff handled the alert of Chidi, his account opens again, and risk_alert makes a new one.
  if no_demo_alert; then open_again chidi; fi
  customer "Ada Obi" ada 08011110001 && customer "Bola Ade" bola 08011110002 && customer "Chidi Eze" chidi 08011110003 || return 1
  BOLA=$(number_of bola)
  jq -nc --arg n "$BOLA" '{bola:$n}' > /tmp/www/people.json
  unlock_pin ada; unlock_pin bola; unlock_pin chidi
  first_transfers; risk_alert; waiting_payout; waiting_ticket; waiting_papers
  forget_beneficiaries ada; forget_beneficiaries bola; forget_beneficiaries chidi
}

# One small public file: whom a new visitor can pay.
mkdir -p /tmp/www && busybox-extras httpd -p 8089 -h /tmp/www

while true; do
  if round; then [[ -f /tmp/ready ]] || log "the demo is ready"; touch /tmp/ready; sleep 300; else sleep 15; fi
done
