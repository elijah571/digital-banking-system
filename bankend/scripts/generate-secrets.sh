#!/usr/bin/env bash
# Fills the signing keys in bankend/.env with random values. It makes .env from .env.example if there is none.
# Only an empty or placeholder key is replaced: a key that you already set stays as it is. No value is printed.
#   ./scripts/generate-secrets.sh
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ ! -f .env ]]; then
  (umask 077 && cp .env.example .env)
  echo "made   .env from .env.example"
fi
for name in JWT_SECRET INTERNAL_JWT_SECRET OTP_HMAC_KEY PIN_PEPPER PIN_OTP_HMAC_KEY; do
  current=$(grep -E "^$name=" .env | tail -1 | cut -d= -f2- || true)
  case "$current" in
    ""|change-me*|replace-with*)
      new=$(openssl rand -hex 48)
      if grep -qE "^$name=" .env; then
        sed -i.tmp "s|^$name=.*|$name=$new|" .env && rm -f .env.tmp
      else
        printf '%s=%s\n' "$name" "$new" >> .env
      fi
      echo "new    $name" ;;
    *) echo "kept   $name" ;;
  esac
done
