#!/usr/bin/env bash
# Fills the signing keys and the database passwords in an env file with random values. It makes .env from .env.example if there is none.
# Only an empty or placeholder key is replaced: a key that you already set stays as it is. No value is printed.
#   ./scripts/generate-secrets.sh             # bankend/.env
#   ./scripts/generate-secrets.sh prod.env    # another file, which must exist
set -euo pipefail
cd "$(dirname "$0")/.."
FILE=${1:-.env}
if [[ ! -f "$FILE" ]]; then
  [[ "$FILE" == .env ]] || { echo "$FILE does not exist"; exit 1; }
  (umask 077 && cp .env.example .env)
  echo "made   .env from .env.example"
  NEW_FILE=yes
fi

value() { grep -E "^$1=" "$FILE" | tail -1 | cut -d= -f2- || true; }

put() {
  if grep -qE "^$1=" "$FILE"; then
    sed -i.tmp "s|^$1=.*|$1=$2|" "$FILE" && rm -f "$FILE.tmp"
  else
    [[ -z "$(tail -c 1 "$FILE")" ]] || echo >> "$FILE"   # the last line may have no end of line
    printf '%s=%s\n' "$1" "$2" >> "$FILE"
  fi
}

# MySQL keeps the root password of its first start, so an existing file keeps its value.
if [[ "${NEW_FILE:-}" == yes ]]; then
  put MYSQL_ROOT_PASSWORD "$(openssl rand -hex 24)"
  echo "new    MYSQL_ROOT_PASSWORD"
fi

missing() { case "$1" in ""|change-me*|replace-with*) return 0 ;; *) return 1 ;; esac; }

for name in OTP_HMAC_KEY PIN_PEPPER PIN_OTP_HMAC_KEY KYC_ENCRYPTION_KEY \
  AUTH_DB_PASSWORD ACCOUNT_DB_PASSWORD WALLET_DB_PASSWORD TRANSACTION_DB_PASSWORD PAYMENT_DB_PASSWORD FRAUD_DB_PASSWORD NOTIFICATION_DB_PASSWORD; do
  if missing "$(value "$name")"; then
    put "$name" "$(openssl rand -hex 48)"
    echo "new    $name"
  else
    echo "kept   $name"
  fi
done

# P-256 key pairs: LOGIN signs the logins of customers and staff (auth-service), and each service that calls another one has its own. The public key is always made from the private one, so they match.
for name in LOGIN TRANSACTION_SERVICE WALLET_SERVICE PAYMENT_SERVICE FRAUD_SERVICE NOTIFICATION_SERVICE; do
  private=$(value "${name}_PRIVATE_KEY")
  if missing "$private"; then
    private=$(openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 | openssl pkcs8 -topk8 -nocrypt -outform DER | openssl base64 -A)
    put "${name}_PRIVATE_KEY" "$private"
    echo "new    $name key pair"
  else
    echo "kept   $name key pair"
  fi
  put "${name}_PUBLIC_KEY" "$(printf '%s' "$private" | openssl base64 -d -A | openssl pkey -inform DER -pubout -outform DER | openssl base64 -A)"
done

for old in JWT_SECRET INTERNAL_JWT_SECRET; do
  if grep -qE "^$old=" "$FILE"; then
    echo "note   $old is not used any more. You can delete that line."
  fi
done
