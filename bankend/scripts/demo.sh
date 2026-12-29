#!/usr/bin/env bash
# The public demo: made-up people, no real money. See docs/demo.md.
#   ./scripts/demo.sh up [domain]   start it, and build it the first time. With a domain it uses ports 80 and 443 and makes HTTPS.
#   ./scripts/demo.sh backup        save the database to ~/elipay-backups and keep the last 7
#   ./scripts/demo.sh restore FILE  put a backup back
#   ./scripts/demo.sh reset         delete ALL data, also the people who signed up. It asks first.
#   ./scripts/demo.sh auto on       on a server: install new code from GitHub by itself (auto off stops it)
#   ./scripts/demo.sh update        look for new code on GitHub now, and install it when the tests passed
#   ./scripts/demo.sh stop          stop it and keep its data
#   ./scripts/demo.sh status        what is running, and what the keeper did
set -euo pipefail
cd "$(dirname "$0")/.."
FILE=demo.env
PROJECT=elipay-demo
DC=(docker compose -p "$PROJECT" --env-file "$FILE" -f compose.yaml -f compose.demo.yaml)

value() { grep -E "^$1=" "$FILE" | tail -1 | cut -d= -f2- || true; }
put() {
  if grep -qE "^$1=" "$FILE"; then sed -i.tmp "s|^$1=.*|$1=$2|" "$FILE" && rm -f "$FILE.tmp"; else printf '%s=%s\n' "$1" "$2" >> "$FILE"; fi
}

settings() {
  if [[ ! -f "$FILE" ]]; then
    (umask 077 && cp .env.example "$FILE")
    put MYSQL_ROOT_PASSWORD "$(openssl rand -hex 24)"
    put ADMIN_EMAIL admin1@demo.elipay.example
    put ADMIN_PASSWORD "Aa1$(openssl rand -hex 20)"
    put SECOND_ADMIN_EMAIL admin2@demo.elipay.example
    put SECOND_ADMIN_PASSWORD "Bb2$(openssl rand -hex 20)"
    put DEMO_PASSWORD Demo-Bank-2026
    echo "made $FILE with new random secrets"
  fi
  ./scripts/generate-secrets.sh "$FILE" > /dev/null
  if [[ "$(value STRIPE_SECRET_KEY)" == sk_live_* || "$(value STRIPE_PUBLISHABLE_KEY)" == pk_live_* ]]; then
    echo "The demo must not use a live Stripe key. Use a test key in $FILE."; exit 1
  fi
}

# With a mailbox (SMTP_MAIL and SMTP_PASSWORD in demo.env) people sign up with their real email. Without it nobody can sign up.
mail() {
  if [[ -n "$(value SMTP_MAIL)" && -n "$(value SMTP_PASSWORD)" ]]; then
    [[ "$(value MAIL_FROM)" != *example.com* ]] || put MAIL_FROM "$(value SMTP_MAIL)"
    put DEMO_MAIL_LOG_ONLY false; put DEMO_SIGN_UP_DOMAINS ""
    echo "emails: sent from $(value SMTP_MAIL)"
  else
    put DEMO_MAIL_LOG_ONLY true; put DEMO_SIGN_UP_DOMAINS demo.elipay.example
    echo "emails: OFF, so nobody can create an account. Put SMTP_MAIL and SMTP_PASSWORD in $FILE to turn them on."
  fi
}

# With Monnify sandbox keys in demo.env, a transfer to a real bank name goes to the sandbox. The simulated banks always work.
payouts() {
  local url
  if [[ -z "$(value MONNIFY_API_KEY)" || -z "$(value MONNIFY_SECRET_KEY)" || -z "$(value MONNIFY_SOURCE_ACCOUNT_NUMBER)" ]]; then
    put DEMO_PAYOUT_PROVIDER simulator
    echo "bank transfers: simulated banks only"
    return
  fi
  url=$(value MONNIFY_BASE_URL)
  if [[ -n "$url" && "$url" != https://sandbox.monnify.com ]]; then
    echo "The demo must use the Monnify sandbox: MONNIFY_BASE_URL=https://sandbox.monnify.com in $FILE."; exit 1
  fi
  put DEMO_PAYOUT_PROVIDER monnify
  [[ -n "$(value DEMO_PAYOUT_TAG)" ]] || put DEMO_PAYOUT_TAG "$(openssl rand -hex 5)"
  echo "bank transfers: simulated banks and the Monnify sandbox"
}

address() {
  local site=${1:-} url
  if [[ -n "$site" ]]; then
    [[ "$site" =~ ^[A-Za-z0-9.-]+\.[A-Za-z]{2,}$ ]] || { echo "Give only the domain, such as bank.example.com"; exit 1; }
    put DEMO_SITE "$site"; put DEMO_HTTP_PORT 80; put DEMO_HTTPS_PORT 443; url="https://$site"
  elif [[ -n "$(value DEMO_URL)" && "$(value DEMO_SITE)" != :80 ]]; then
    return   # the domain of the last time
  elif [[ -n "${CODESPACE_NAME:-}" ]]; then
    put DEMO_SITE :80; url="https://$CODESPACE_NAME-8088.${GITHUB_CODESPACES_PORT_FORWARDING_DOMAIN:-app.github.dev}"
  else
    put DEMO_SITE :80; url=http://localhost:8088
  fi
  put DEMO_URL "$url"; put PASSWORD_RESET_URL "$url/reset-password"; put CORS_ALLOWED_ORIGINS "$url"
}

start() {
  # One image at a time: building all of them together needs more memory than a small server has.
  COMPOSE_PARALLEL_LIMIT=1 "${DC[@]}" build
  "${DC[@]}" up -d --wait --wait-timeout 1200
  "${DC[@]}" exec -T redis redis-cli del banks:provider-list > /dev/null   # the keys may be new, so the bank list too
  docker image prune -f --filter "label=com.docker.compose.project=$PROJECT" > /dev/null || true   # old images fill the disk
  # Each build leaves some GB. The newest 5 GB stay, so the next build is still fast. An older Docker knows only the second name.
  { docker builder prune -f --max-used-space 5GB || docker builder prune -f --keep-storage 5GB; } > /dev/null 2>&1 || true
  echo
  echo "The demo is ready: $(value DEMO_URL)"
}

DATABASES="auth_db account_db wallet_db transaction_db payment_db fraud_detection_db notification_db"
BACKUPS=${BACKUP_DIR:-$HOME/elipay-backups}

# Only a person who types DELETE gets past this, so a cron job cannot.
sure() {
  local answer=""
  echo "$1"
  read -r -p "Type DELETE to go on: " answer || true
  [[ "$answer" == DELETE ]] || { echo "Stopped. Nothing was changed."; exit 1; }
}

backup() {
  local file
  mkdir -p "$BACKUPS" && chmod 700 "$BACKUPS"
  file="$BACKUPS/elipay-$(date +%Y%m%d-%H%M%S).sql.gz"
  # One transaction, so the databases of all services are from the same moment.
  (umask 077 && "${DC[@]}" exec -T mysql sh -c "MYSQL_PWD=\$MYSQL_ROOT_PASSWORD exec mysqldump -uroot --single-transaction --set-gtid-purged=OFF --no-tablespaces --databases $DATABASES" \
    | gzip > "$file.part")
  gzip -dc "$file.part" | tail -1 | grep -q "Dump completed" || { echo "The backup is not complete: $file.part"; exit 1; }
  mv "$file.part" "$file"
  ls -1t "$BACKUPS"/elipay-*.sql.gz | tail -n +15 | xargs -r rm -f
  echo "saved $file ($(du -h "$file" | cut -f1))"
}

restore() {
  local file=${1:-}
  [[ -f "$file" ]] || { echo "Give a backup file: ./scripts/demo.sh restore $BACKUPS/<file>"; exit 1; }
  gzip -dc "$file" | tail -1 | grep -q "Dump completed" || { echo "This backup is not complete: $file"; exit 1; }
  sure "This replaces ALL data of now with the backup $(basename "$file")."
  "${DC[@]}" down
  "${DC[@]}" up -d --wait mysql
  { for db in $DATABASES; do echo "DROP DATABASE IF EXISTS $db;"; done; gzip -dc "$file"; } \
    | "${DC[@]}" exec -T mysql sh -c 'MYSQL_PWD=$MYSQL_ROOT_PASSWORD exec mysql -uroot'
  start
}

# "passed", "waiting" or "failed": what the GitHub tests say about a commit of this public repository.
tests_of() {
  local repo answer
  repo=$(git remote get-url origin | sed -E 's#^(https://github.com/|git@github.com:)##; s#\.git$##')
  answer=$(curl -fsS --max-time 20 "https://api.github.com/repos/$repo/commits/$1/check-runs?per_page=100") || return 1
  python3 -c '
import json, sys
runs = json.load(sys.stdin)["check_runs"]
if any(r["conclusion"] not in (None, "success", "skipped", "neutral") for r in runs): print("failed")
elif not runs or any(r["status"] != "completed" for r in runs): print("waiting")
else: print("passed")' <<< "$answer"
}

# The server asks GitHub, so GitHub needs no key of this server, and no port is open for it.
update() {
  local now new state
  exec 9> "$HOME/.elipay-update.lock"
  flock -n 9 || { echo "Another update is running."; return 0; }
  git fetch -q origin main
  now=$(git rev-parse HEAD); new=$(git rev-parse origin/main)
  [[ "$now" != "$new" ]] || { [[ ! -t 1 ]] || echo "Nothing new. This is ${now:0:7}."; return 0; }
  git diff --quiet HEAD || { echo "$(date '+%F %T') not updated: somebody changed files on this server. Run git status to see them."; return 1; }
  state=$(tests_of "$new") || { echo "$(date '+%F %T') GitHub did not answer. The next try is in 5 minutes."; return 0; }
  if [[ "$state" != passed ]]; then
    # A person sees it each time. The log of the server gets one line for each state.
    [[ ! -t 1 && "$(cat "$HOME/.elipay-update.state" 2> /dev/null)" == "$new $state" ]] || echo "$(date '+%F %T') ${new:0:7} is not installed: the GitHub tests say \"$state\"."
    echo "$new $state" > "$HOME/.elipay-update.state"
    return 0
  fi
  echo "$(date '+%F %T') installing ${new:0:7}"
  backup
  git merge -q --ff-only origin/main
  # The new version of this script does the rest. When a build fails, the old containers keep running.
  if ./scripts/demo.sh up; then echo "$(date '+%F %T') ${new:0:7} is live"; else echo "$(date '+%F %T') FAILED: ${new:0:7} did not start. Run ./scripts/demo.sh up to see why."; return 1; fi
}

auto() {
  local others line
  others=$(crontab -l 2> /dev/null | grep -vE 'demo\.sh (update|reset|backup)' || true)
  line="cd $PWD && ./scripts/demo.sh"
  case "$1" in
    on) printf '%s\n' "$others" "*/5 * * * * $line update >> \$HOME/demo-update.log 2>&1" "0 3 * * * $line backup >> \$HOME/demo-backup.log 2>&1" | sed '/^$/d' | crontab - ;;
    off) printf '%s\n' "$others" "0 3 * * * $line backup >> \$HOME/demo-backup.log 2>&1" | sed '/^$/d' | crontab - ;;
    *) echo "Use: ./scripts/demo.sh auto on, or auto off"; exit 1 ;;
  esac
  crontab -l
}

case "${1:-}" in
  up) settings; mail; payouts; address "${2:-}"; start ;;
  # A fresh database counts its payouts from 1 again, but Monnify remembers the old ones: a new tag keeps them apart.
  reset) sure "This deletes ALL data, also the people who signed up."; settings; mail; put DEMO_PAYOUT_TAG "$(openssl rand -hex 5)"; payouts; address; "${DC[@]}" down --volumes=false; docker volume rm -f "${PROJECT}_mysql_data_lts97" > /dev/null; start ;;
  backup) backup ;;
  restore) restore "${2:-}" ;;
  update) update ;;
  auto) auto "${2:-}" ;;
  stop) "${DC[@]}" down ;;
  status) "${DC[@]}" ps --format 'table {{.Service}}\t{{.Status}}'; "${DC[@]}" logs --no-log-prefix --tail 15 demo-keeper ;;
  *) sed -n '2,10p' "$0"; exit 1 ;;
esac
