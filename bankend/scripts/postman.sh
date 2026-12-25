#!/usr/bin/env bash
# Gets this computer ready for the Postman collection. See postman/README.md.
#   ./scripts/postman.sh start   bank payouts use the simulator, and emails of made-up customers are kept for Postman
#   ./scripts/postman.sh stop    back to your own settings
# It never changes .env. "start" writes postman/local.postman_environment.json, which holds your admin passwords: never commit or share it.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=postman/local.postman_environment.json
SERVICES=(notification-service wallet-service payment-service)
value() { grep -E "^$1=" .env | tail -1 | cut -d= -f2- || true; }

[[ -f .env ]] || { echo "There is no .env yet. Run ./scripts/generate-secrets.sh first."; exit 1; }
case "${1:-}" in
  start)
    for key in ADMIN_EMAIL ADMIN_PASSWORD SECOND_ADMIN_EMAIL SECOND_ADMIN_PASSWORD; do
      [[ -n "$(value $key)" ]] || { echo "$key is empty in .env. The tests need two super admins."; exit 1; }
    done
    if [[ "$(value STRIPE_SECRET_KEY)" == sk_live_* ]]; then echo "Refused: .env has a live Stripe key."; exit 1; fi
    PAYOUT_PROVIDER=simulator DEMO_INBOX_ADDRESSES=@postman.example docker compose up -d --build --wait --wait-timeout 900 "${SERVICES[@]}"
    port=$(value GATEWAY_PORT)
    rm -f "$OUT"
    (umask 077; jq -n --arg url "http://localhost:${port:-8080}" --arg a "$(value ADMIN_EMAIL)" --arg ap "$(value ADMIN_PASSWORD)" \
      --arg b "$(value SECOND_ADMIN_EMAIL)" --arg bp "$(value SECOND_ADMIN_PASSWORD)" --arg s "$(value STRIPE_WEBHOOK_SECRET)" \
      '{name: "ELI-PAY local", values: [
        {key: "baseUrl", value: $url, enabled: true}, {key: "inboxUrl", value: "http://localhost:8086", enabled: true},
        {key: "adminEmail", value: $a, enabled: true}, {key: "adminPassword", value: $ap, type: "secret", enabled: true},
        {key: "admin2Email", value: $b, enabled: true}, {key: "admin2Password", value: $bp, type: "secret", enabled: true},
        {key: "stripeWebhookSecret", value: $s, type: "secret", enabled: true}]}' > "$OUT")
    echo "Ready. Import these two files in Postman, and choose the environment \"ELI-PAY local\":"
    echo "  $PWD/postman/digital-banking.postman_collection.json"
    echo "  $PWD/$OUT"
    ;;
  stop)
    docker compose up -d --wait --wait-timeout 900 "${SERVICES[@]}"
    rm -f "$OUT"
    echo "Your own settings are back."
    ;;
  *) sed -n '2,5p' "$0"; exit 1 ;;
esac
