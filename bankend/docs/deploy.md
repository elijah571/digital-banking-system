# Deployment configuration

Compose reads configuration from `bankend/prod.env` when deployed with `--env-file`; never commit that file. Keep credentials in a deployment secrets manager in production.

## Bank payouts

`PAYOUT_PROVIDER` is shared by wallet-service and payment-service and must have the same value in both:

| Variable | Default | Purpose |
| --- | --- | --- |
| `PAYOUT_PROVIDER` | `simulator` | Select `simulator` or `flutterwave`. The simulator is the local, test, and CI default; Flutterwave is the preferred external provider. Must be the same value in wallet-service and payment-service. |
| `FLUTTERWAVE_SECRET_KEY` | empty | Required for Flutterwave. Use a test key (`FLWSECK_TEST-...`) outside the `prod` profile and a live key only with the `prod` profile. Never logged; never exposed to the frontend. |
| `FLUTTERWAVE_WEBHOOK_SECRET` | empty | The dashboard "secret hash". Set the dashboard webhook URL to `https://<your public gateway address>/webhooks/flutterwave`: the gateway passes that one path on. `/webhooks/flutterwave` compares it to the `verif-hash` header. Required for Flutterwave. |
| `FLUTTERWAVE_ENCRYPTION_KEY` | empty | Flutterwave encryption key. Not used for NGN bank transfers; kept only for flows that require it. Never logged. |
| `FLUTTERWAVE_BASE_URL` | `https://api.flutterwave.com/v3` | Flutterwave V3 API base URL; override only for a controlled test stub. |
| `OWN_BANK_CODE` | required | Bank code for this bank. Transfers with this code use the internal transaction flow. |
| `OWN_BANK_NAME` | required | Display name included in the wallet bank list. |
| `WITHDRAWAL_MIN` | required | Minimum outbound amount in NGN. |
| `WITHDRAWAL_MAX` | required | Maximum outbound amount in NGN. |
| `WITHDRAWAL_DAILY_MAX` | required | Shared daily outbound limit per source account. |
| `WITHDRAWAL_APPROVAL_THRESHOLD` | required | Amount at or above which an administrator must approve. |
| `OUTBOUND_FEE` | `0.00` | Flat NGN fee held with a withdrawal or external transfer. |
| `PAYOUT_SIM_DEFAULT_OUTCOME` | `success` | Simulator outcome for ordinary account numbers. |
| `PAYOUT_SIM_DELAY_MS` | `0` | Simulator send/status delay in milliseconds. |

Flutterwave payouts require an enabled Transfers capability and sufficient provider test balance for the transfer and its fee. Transfers stay asynchronous: the wallet settles only after status verification, and a signed webhook is a trigger to verify status. A test key must be used for sandbox checks; test mode does not move live funds. Do not use a live key for smoke tests.

Flutterwave V3 transfers take the bank code and account number inline, so payment-service creates no recipient and persists no bank account numbers. Account resolution and transfer requests are sent directly to Flutterwave; the wallet verifies the returned reference, amount, and currency before it moves any ledger money.

## Shared Compose variables

The following variables are read by the Compose files. Required values have no production-safe default; set them in the environment or secrets manager before deployment.

| Variable | Purpose |
| --- | --- |
| `MYSQL_HOST`, `MYSQL_PORT` | Managed MySQL endpoint. |
| `<NAME>_DB_PASSWORD` for `AUTH`, `ACCOUNT`, `WALLET`, `TRANSACTION`, `PAYMENT`, `FRAUD` and `NOTIFICATION` | Password of the MySQL user of one service. That user reaches only the database of that service. Made by the same script as the service keys. |
| `MYSQL_SSL_MODE` | MySQL Connector/J TLS mode; production defaults to `VERIFY_IDENTITY`. |
| `KAFKA_BROKER`, `KAFKA_CA_CERT`, `KAFKA_ACCESS_CERT`, `KAFKA_ACCESS_KEY` | Managed Kafka bootstrap address and mutual-TLS credentials. |
| `REDIS_URL`, `REDIS_SSL_ENABLED` | Managed Redis URI and TLS setting. Set the URI to `redis://default:<URL-encoded-password>@<host>:6379` (omit the `redis-cli --tls -u` wrapper); TLS is enabled by default. |
| `LOGIN_PRIVATE_KEY`, `LOGIN_PUBLIC_KEY` | Key pair for the login tokens of customers and staff. The private key makes them and goes only to auth-service. Every service that checks a login gets the public key. Made by the same script as the service keys. |
| `<NAME>_SERVICE_PRIVATE_KEY`, `<NAME>_SERVICE_PUBLIC_KEY` for `TRANSACTION`, `WALLET`, `PAYMENT`, `FRAUD` and `NOTIFICATION` | One key pair for each service that calls another one. The private key signs its service tokens and goes only to that service. The services it calls get the public key. Make missing ones with `./scripts/generate-secrets.sh prod.env`. |
| `PIN_PEPPER` | Secret pepper for wallet PIN hashing. |
| `PIN_OTP_HMAC_KEY` | HMAC key for wallet PIN verification codes. |
| `KYC_ENCRYPTION_KEY` | Locks the identity papers of customers in the database (AES-256-GCM). Goes only to account-service. Keep a safe copy: with another key the saved papers cannot be opened. |
| `OTP_HMAC_KEY` | HMAC key for transaction OTPs. |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Initial administrator credentials. Replace the password after provisioning. |
| `SECOND_ADMIN_EMAIL`, `SECOND_ADMIN_PASSWORD` | A second super admin, a different person with a different password. The email must not be registered yet. |
| `STRIPE_PUBLISHABLE_KEY`, `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET` | Stripe card deposit integration. |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_MAIL`, `SMTP_PASSWORD`, `MAIL_FROM` | Outbound email delivery. |
| `MAIL_LOG_CONTENT` | Development-only message logging switch; keep disabled in production. |
| `PASSWORD_RESET_URL` | The page of the website where a person chooses a new password. |
| `CORS_ALLOWED_ORIGINS` | Allowed browser origins. Set explicit origins for production. |
| `GATEWAY_PORT`, `REDIS_HOST_PORT` | Host ports for the gateway and Redis in the development Compose file. |

Money configuration also includes `CARD_DEPOSIT_MIN`, `WITHDRAWAL_MIN`, `WITHDRAWAL_MAX`, `WITHDRAWAL_DAILY_MAX`, `WITHDRAWAL_APPROVAL_THRESHOLD`, and `OUTBOUND_FEE`. Their defaults and service-specific runtime settings are documented in the service `application.yml` files. PIN secrets must be at least 32 bytes.

## Secret checks at startup

Every service checks its own secrets before it takes a request (`SecretRules` in `banking-common`). It does not start when `OTP_HMAC_KEY`, `PIN_PEPPER` or `PIN_OTP_HMAC_KEY` is missing, shorter than 32 bytes, not random, a placeholder, or the same as another one. The same goes for a login or service key that is missing or not valid, and for a private key that does not match its public key. A placeholder for a Stripe, Flutterwave, Monnify or SMTP secret is refused too; leave it empty when it is not used. With the `prod` profile, an empty or default `MYSQL_PASSWORD` is also refused. The error names the setting and never its value. Changing `PIN_PEPPER` makes every existing PIN invalid.

## Changing a service key

Stop all services, empty the two lines of that service in the env file, run `./scripts/generate-secrets.sh <file>`, and start all services again. Old and new keys do not work together. Service tokens last five minutes, so nothing else has to change.

## Admin credit and deduct

Adding money to an account, or taking it away, needs two super admins:

1. The first admin asks: `PUT /api/v1/admin/accounts/{accountNumber}/credit` (or `/deduct`) with `amount`, `reason` and an `Idempotency-Key` header. The answer is `202` with an `id`. No money moves.
2. A second admin looks at `GET /api/v1/admin/adjustments`, and calls `POST /api/v1/admin/adjustments/{id}/approve`, or `/reject?reason=...`. Only an approval moves the money.

The requester and the owner of the account cannot approve. A request that nobody decides within `ADMIN_ADJUSTMENT_EXPIRES_AFTER` (24 hours) expires. Every step is in the audit log.

## Staff access

Two super admins are made at the first start, from `ADMIN_*` and `SECOND_ADMIN_*`. They must be two different people. After that:

- **Giving or changing staff access** (`PATCH /api/v1/users/{id}` with a staff `role`, or enabling a disabled staff member) answers `202` with a request. Another super admin looks at `GET /api/v1/users/access-requests`, and calls `POST /api/v1/users/access-requests/{id}/approve` or `/reject`. A request expires after 24 hours (`STAFF_ACCESS_REQUEST_TTL`).
- **Taking access away** (role `USER`, or `enabled: false`) works at once. Use it when a login may be stolen.

If only one super admin is left, nobody can approve. Set `SECOND_ADMIN_EMAIL` to a new email with a new password and restart auth-service: it makes that super admin. Remove both passwords from the env file after the first login and password change.

## Changing the login key

Stop all services, empty `LOGIN_PRIVATE_KEY` and `LOGIN_PUBLIC_KEY`, run `./scripts/generate-secrets.sh <file>`, and start all services again. Access tokens made with the old key stop working. Refresh tokens do not use this key, so customers stay logged in: the app gets a new access token.

## Database users

Each service has its own MySQL database and its own user (`scripts/db-users.sh`):

| Service | Database | User |
| --- | --- | --- |
| auth-service | `auth_db` | `auth_svc` |
| account-service | `account_db` | `account_svc` |
| wallet-service | `wallet_db` | `wallet_svc` |
| transaction-service | `transaction_db` | `transaction_svc` |
| payment-service | `payment_db` | `payment_svc` |
| fraud-detection-service | `fraud_detection_db` | `fraud_svc` |
| notification-service | `notification_db` | `notification_svc` |

In development, Compose makes them at every start. In production, an administrator makes them before the first start, and again after a password change:

```bash
./scripts/generate-secrets.sh prod.env
read -r  -p "MySQL admin user: " MYSQL_ADMIN_USER
read -rs -p "MySQL admin password: " MYSQL_ADMIN_PASSWORD
export MYSQL_ADMIN_USER MYSQL_ADMIN_PASSWORD
docker compose --env-file prod.env -f compose.yaml -f compose.prod.yaml run --rm db-users
unset MYSQL_ADMIN_USER MYSQL_ADMIN_PASSWORD
```

Do not write the admin login in `prod.env`: the services do not need it. The admin needs `CREATE USER` and the right to grant. MySQL must allow triggers from normal users (`log_bin_trust_function_creators=1`) while binary logging is on.

`MYSQL_USER`, `MYSQL_PASSWORD` and `MYSQL_DATABASE` in the env file are not used any more. An older production install kept all tables in one shared database. This change does not move them: the services would start with empty databases. Move the tables of each service to its new database first, including its `*_flyway_schema_history` table.

To change one database password: empty its line in the env file, run `./scripts/generate-secrets.sh <file>`, run `db-users` again, and restart that service.

## Production Compose

Make the database users (above), provide the managed Kafka TLS credentials, and set `REDIS_URL` to the managed Redis connection URI. Then run `docker compose --env-file prod.env -f compose.yaml -f compose.prod.yaml up -d --build`. Bundled MySQL, Redis, and Kafka containers are opt-in profiles (`local-mysql`, `local-redis`, and `local-kafka`); normal production startup uses managed infrastructure. The production override enables the `prod` Spring profile, verifies MySQL server identity, suppresses internal service host ports, and leaves only the API gateway published. The payment-service rejects a test key under `prod`; use the simulator until a live payout integration is configured.

For local Flutterwave sandbox development, set `PAYOUT_PROVIDER=flutterwave` with a test secret key (`FLWSECK_TEST-...`), the test webhook secret hash, and the default base URL. Start with bank listing and account resolution, then run one small transfer to a Flutterwave test account. Verify the payout through the API (`GET /api/v1/wallet/payouts/{id}`) and confirm the webhook is delivered to `/webhooks/flutterwave`. Expose the gateway (port 8080, or `GATEWAY_PORT`) with ngrok and set the public `https://<id>.ngrok-free.app/webhooks/flutterwave` URL and the matching secret hash in the Flutterwave dashboard; the ngrok URL changes per session and never belongs in source or Compose. Keep this separate from the throwaway simulator smoke test.

## GitHub release deployment

`ci.yml` runs service integration tests and the throwaway Compose smoke test on pushes and pull requests. Publishing a GitHub Release triggers `release.yml`, which deploys its tag to staging first and then production. Production is skipped if staging deployment fails. Each job checks out the tagged revision on the host and runs the production Compose build with health checks.

Configure a `staging` and `production` GitHub Environment. In each environment, add these variables and secrets:

| Name | Type | Purpose |
| --- | --- | --- |
| `DEPLOY_HOST` | Variable | SSH host name covered by the known-hosts file. |
| `DEPLOY_USER` | Variable | SSH account that can update the checkout and run Docker Compose. |
| `DEPLOY_APP_DIR` | Variable | Existing checkout root containing `bankend/` and a remote named `origin`. |
| `DEPLOY_SSH_KEY` | Secret | Private key for the deploy account. |
| `DEPLOY_KNOWN_HOSTS` | Secret | Pinned SSH host-key line(s); the workflow refuses unverified host keys. |

If an environment has no `DEPLOY_HOST`, its release job reports a skip. The deploy host must already have the project checkout, `bankend/.env`, Docker Engine, and Docker Compose. The workflow never copies `.env` or prints its values. Use GitHub Environment protection rules to require approval before the production job.

## Rollback

Start `rollback.yml` from Actions with the target environment and a tag or commit. The workflow stops `api-gateway` before changing the host checkout, rebuilds and starts the rollback service versions, and leaves the gateway stopped by default. This pause prevents new customer requests while operators reconcile the ledger after a rollback across the ledger release (D15).

With the gateway stopped, inspect the account-service logs and database-backed reconciliation using the operator's approved internal access procedure. Do not reopen customer traffic until reconciliation reports `clean: true`; if it reports issues, keep the gateway stopped and resolve them first. After reconciliation, rerun the rollback workflow for the same revision with `reconciliation_confirmed=true` to start the gateway. That input is an operator attestation; the workflow does not infer reconciliation from a green container health check.
