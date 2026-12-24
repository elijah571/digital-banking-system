#!/usr/bin/env bash
# Gives each service its own MySQL database and its own user. A user can reach its own database and no other one, so a break-in at one
# service does not open the data of the others (DB-1).
#
# Development: compose.yaml runs this at every "docker compose up", in the db-users container.
# Production: an administrator runs it once, see docs/deploy.md.
# It is safe to run again: data stays, and a changed password in the env file becomes the new password. It never prints a password.
#
# Input: MYSQL_HOST, MYSQL_PORT, MYSQL_ADMIN_USER, MYSQL_ADMIN_PASSWORD, MYSQL_SSL_MODE, MYSQL_SSL_CA, and <NAME>_DB_PASSWORD for each service.
set -euo pipefail

RIGHTS="SELECT, INSERT, UPDATE, DELETE, CREATE, DROP, REFERENCES, INDEX, ALTER, CREATE TEMPORARY TABLES, TRIGGER"   # what Flyway and the service use
SERVICES="AUTH:auth_svc:auth_db ACCOUNT:account_svc:account_db WALLET:wallet_svc:wallet_db TRANSACTION:transaction_svc:transaction_db
PAYMENT:payment_svc:payment_db FRAUD:fraud_svc:fraud_detection_db NOTIFICATION:notification_svc:notification_db"

fail() { echo "db-users: $1" >&2; exit 1; }

[[ -n "${MYSQL_ADMIN_PASSWORD:-}" ]] || fail "the MySQL admin password is empty. In development, set MYSQL_ROOT_PASSWORD in .env."
seen=" "
for entry in $SERVICES; do
  variable="${entry%%:*}_DB_PASSWORD"
  password="${!variable:-}"
  [[ ${#password} -ge 16 ]] || fail "$variable is missing or shorter than 16 characters. Run ./scripts/generate-secrets.sh"
  [[ "$password" != *[!A-Za-z0-9._~+=-]* ]] || fail "$variable may only have letters, digits and . _ ~ + = -"
  [[ "$seen" != *" $password "* ]] || fail "$variable is the same as the password of another service"
  seen+="$password "
done

export MYSQL_PWD="$MYSQL_ADMIN_PASSWORD"   # not on the command line, where other processes can read it
client=(mysql --protocol=TCP -h "${MYSQL_HOST:-mysql}" -P "${MYSQL_PORT:-3306}" -u "${MYSQL_ADMIN_USER:-root}" --batch --raw --skip-column-names
  --connect-timeout=5 --ssl-mode="${MYSQL_SSL_MODE:-PREFERRED}")
[[ -z "${MYSQL_SSL_CA:-}" ]] || client+=(--ssl-ca="$MYSQL_SSL_CA")

for attempt in $(seq 1 30); do
  error=$("${client[@]}" -e "SELECT 1" 2>&1 >/dev/null) && break
  [[ "$error" != *"Access denied"* ]] || fail "MySQL refuses the admin password. An existing database keeps the root password from its first start."
  [[ $attempt -lt 30 ]] || fail "cannot reach MySQL: $error"
  sleep 2
done

# True when the user has rights on its own database and on nothing else. The first line, USAGE, means "may log in".
only_own_database() {
  local grants
  grants=$("${client[@]}" -e "SHOW GRANTS FOR '$1'@'%'")
  [[ $(wc -l <<< "$grants") -eq 2 && "$grants" == "GRANT USAGE ON *.* TO"* && "$grants" == *$'\nGRANT '*" ON \`${2//_/\\_}\`.* TO "* \
    && "$grants" != *"GRANT OPTION"* && "$grants" != *"ALL PRIVILEGES"* ]]
}

for entry in $SERVICES; do
  IFS=: read -r name user database <<< "$entry"
  variable="${name}_DB_PASSWORD"
  # In GRANT, a plain _ means "any character", so it is written as \_ here.
  grant="GRANT $RIGHTS ON \`${database//_/\\_}\`.* TO '$user'@'%';"
  "${client[@]}" <<SQL
CREATE DATABASE IF NOT EXISTS \`$database\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS '$user'@'%' IDENTIFIED BY '${!variable}';
ALTER USER '$user'@'%' IDENTIFIED BY '${!variable}';
$grant
SQL
  if ! only_own_database "$user" "$database"; then
    "${client[@]}" <<< "REVOKE ALL PRIVILEGES, GRANT OPTION FROM '$user'@'%'; $grant"   # an older install gave it more
    only_own_database "$user" "$database" || fail "$user has rights outside $database. Look at: SHOW GRANTS FOR '$user'@'%'"
  fi
  echo "ok   $user -> $database only"
done
