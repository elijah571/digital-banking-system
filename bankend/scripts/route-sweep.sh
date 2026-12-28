#!/usr/bin/env bash
set -u

BASE_URL=${BASE_URL:-http://127.0.0.1:8080}
ADMIN_EMAIL=${ADMIN_EMAIL:-}
ADMIN_PASSWORD=${ADMIN_PASSWORD:-}
TRACE_FILE=${TRACE_FILE:-/tmp/route-sweep.tsv}

printf 'method\tpath\tstatus\tclass\n' > "$TRACE_FILE"

failures=0
calls=0

request() {
  local method=$1 path=$2 token=${3:-} body=${4:-} status response
  local -a args=(-sS -o /tmp/route-sweep-body -w '%{http_code}' -X "$method")
  args+=(-H 'Accept: application/json')
  [[ -n "$token" ]] && args+=(-H "Authorization: Bearer $token")
  [[ -n "$body" ]] && args+=(-H 'Content-Type: application/json' --data "$body")
  status=$(curl "${args[@]}" "$BASE_URL$path" 2>/tmp/route-sweep-curl-error || true)
  [[ "$status" =~ ^[0-9]{3}$ ]] || status=000
  calls=$((calls + 1))

  case "$status" in
    200|201|202|204|400|401|403|404|405|409|422|429)
      printf '%s\t%s\t%s\treached\n' "$method" "$path" "$status" >> "$TRACE_FILE"
      ;;
    503)
      if [[ "$path" == "/api/v1/admin/merchants" ]]; then
        printf '%s\t%s\t%s\treached-provider-specific\n' "$method" "$path" "$status" >> "$TRACE_FILE"
      else
        printf '%s\t%s\t%s\tFAILED\n' "$method" "$path" "$status" >> "$TRACE_FILE"
        failures=$((failures + 1))
      fi
      ;;
    000|5??)
      printf '%s\t%s\t%s\tFAILED\n' "$method" "$path" "$status" >> "$TRACE_FILE"
      failures=$((failures + 1))
      ;;
    *)
      printf '%s\t%s\t%s\tunexpected\n' "$method" "$path" "$status" >> "$TRACE_FILE"
      ;;
  esac
}

stamp=$(date +%s)
test_email="route-sweep-$stamp@example.com"
test_password='RouteSweep1!'

register_body=$(jq -nc --arg e "$test_email" --arg p "$test_password" \
  '{email:$e,password:$p,firstName:"Route",lastName:"Sweep"}')
request POST /api/v1/auth/register '' "$register_body"

login_body=$(jq -nc --arg e "$test_email" --arg p "$test_password" \
  '{email:$e,password:$p}')
login_json=$(curl -sS -X POST "$BASE_URL/api/v1/auth/login" \
  -H 'Content-Type: application/json' --data "$login_body")
token=$(jq -r '.accessToken // empty' <<<"$login_json")

account_json=$(curl -sS -H "Authorization: Bearer $token" "$BASE_URL/api/v1/accounts/me")
account_number=$(jq -r '.accountNumber // .number // "SWEEP-NOT-FOUND"' <<<"$account_json")

admin_token=''
if [[ -n "$ADMIN_EMAIL" && -n "$ADMIN_PASSWORD" ]]; then
  admin_login=$(jq -nc --arg e "$ADMIN_EMAIL" --arg p "$ADMIN_PASSWORD" \
    '{email:$e,password:$p}')
  admin_json=$(curl -sS -X POST "$BASE_URL/api/v1/auth/login" \
    -H 'Content-Type: application/json' --data "$admin_login")
  admin_token=$(jq -r '.accessToken // empty' <<<"$admin_json")
fi

# Public routes from the OpenAPI inventories and controllers.
for spec in \
  'POST|/api/v1/auth/resend-verification|{"email":"route-sweep@example.com"}' \
  'POST|/api/v1/auth/refresh|{}' \
  'POST|/api/v1/auth/logout|{}' \
  'POST|/api/v1/auth/forgot-password|{"email":"route-sweep@example.com"}' \
  'POST|/api/v1/auth/reset-password|{"token":"invalid","password":"Invalid1!"}' \
  'POST|/api/v1/auth/change-password|{"oldPassword":"Invalid1!","newPassword":"Invalid2!"}' \
  'POST|/api/v1/auth/verify-email|{"email":"route-sweep@example.com","code":"000000"}' \
  'GET|/api/v1/auth/me|' \
  'GET|/api/v1/notifications|' \
  'POST|/api/v1/notifications/read?upTo=1|' \
  'GET|/api/v1/users|' \
  'GET|/api/v1/users/SWEEP-NOT-FOUND|' \
  'PATCH|/api/v1/users/SWEEP-NOT-FOUND|{}' \
  'POST|/api/v1/accounts/create|{}' \
  'GET|/api/v1/accounts|' \
  'GET|/api/v1/accounts/me|' \
  'GET|/api/v1/accounts/SWEEP-NOT-FOUND|' \
  "GET|/api/v1/accounts/$account_number/balance|" \
  "GET|/api/v1/accounts/$account_number/statement|" \
  "GET|/api/v1/accounts/me/activity|" \
  'POST|/api/v1/accounts/me/freeze|' \
  "GET|/api/v1/wallet/limits?accountNumber=$account_number|" \
  'PUT|/api/v1/accounts/SWEEP-NOT-FOUND/block|{}' \
  'POST|/api/v1/accounts/unblock-requests|' \
  'GET|/api/v1/accounts/unblock-requests|' \
  'POST|/api/v1/accounts/unblock-requests/SWEEP-NOT-FOUND/approve|' \
  'POST|/api/v1/accounts/unblock-requests/SWEEP-NOT-FOUND/reject|' \
  'GET|/api/v1/transactions/risk-alerts|' \
  'POST|/api/v1/transactions/SWEEP-NOT-FOUND/risk-review|' \
  'GET|/api/v1/accounts/verification|' \
  'POST|/api/v1/accounts/verification/identity|{}' \
  'POST|/api/v1/accounts/verification/upgrade|{}' \
  'GET|/api/v1/admin/ledger/reconciliation|' \
  'PUT|/api/v1/admin/accounts/SWEEP-NOT-FOUND/credit|{"amount":"0.01"}' \
  'PUT|/api/v1/admin/accounts/SWEEP-NOT-FOUND/deduct|{"amount":"0.01"}' \
  'GET|/api/v1/users/access-requests|' \
  'POST|/api/v1/users/access-requests/SWEEP-NOT-FOUND/approve|' \
  'POST|/api/v1/users/access-requests/SWEEP-NOT-FOUND/reject|' \
  'GET|/api/v1/admin/adjustments|' \
  'POST|/api/v1/admin/adjustments/SWEEP-NOT-FOUND/approve|' \
  'POST|/api/v1/admin/adjustments/SWEEP-NOT-FOUND/reject|' \
  'GET|/api/v1/admin/audit|' \
  'GET|/api/v1/admin/merchants|' \
  'GET|/api/v1/admin/payouts|' \
  'POST|/api/v1/admin/payouts/SWEEP-NOT-FOUND/reroute|{}' \
  'POST|/api/v1/admin/payouts/SWEEP-NOT-FOUND/cancel-and-refund|{}' \
  'GET|/api/v1/banks|' \
  'POST|/api/v1/transfers/name-enquiry|{}' \
  'POST|/api/v1/wallet/pin|{"pin":"000000"}' \
  'POST|/api/v1/wallet/pin/otp|{}' \
  'GET|/api/v1/wallet/deposits/SWEEP-NOT-FOUND|' \
  'POST|/api/v1/wallet/deposits|{}' \
  'POST|/api/v1/wallet/withdrawals|{}' \
  'GET|/api/v1/wallet/withdrawals/SWEEP-NOT-FOUND|' \
  'POST|/api/v1/wallet/withdrawals/SWEEP-NOT-FOUND/approve|{}' \
  'POST|/api/v1/wallet/withdrawals/SWEEP-NOT-FOUND/reject|{}' \
  'POST|/api/v1/wallet/withdrawals/SWEEP-NOT-FOUND/cancel|{}' \
  'GET|/api/v1/wallet/payouts/SWEEP-NOT-FOUND|' \
  'POST|/api/v1/wallet/payouts/SWEEP-NOT-FOUND/approve|{}' \
  'POST|/api/v1/wallet/payouts/SWEEP-NOT-FOUND/reject|{}' \
  'POST|/api/v1/transactions|{}' \
  'GET|/api/v1/transactions|' \
  'GET|/api/v1/transactions/SWEEP-NOT-FOUND|' \
  "GET|/api/v1/transactions/account/$account_number|" \
  'POST|/api/v1/transactions/SWEEP-NOT-FOUND/verify|{}' \
  'POST|/api/v1/payments/create-order|{}' \
  'POST|/api/v1/payments/webhook|{}' \
  'POST|/webhooks/flutterwave|{}'
do
  IFS='|' read -r method path body <<< "$spec"
  route_token=$token
  case "$path" in
    /api/v1/admin/*|/api/v1/users*) route_token=$admin_token ;;
  esac
  [[ -n "$body" ]] && request "$method" "$path" "$route_token" "$body" || request "$method" "$path" "$route_token"
done

echo "route sweep: $calls calls, $failures failed"
exit "$failures"
