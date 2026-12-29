# ELI-PAY: Digital Banking System

[![CI](https://github.com/elijah571/digital-banking-system/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/elijah571/digital-banking-system/actions/workflows/ci.yml)
![Java 25](https://img.shields.io/badge/Java-25-orange)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4-6DB33F)
![React 18](https://img.shields.io/badge/React-18-61DAFB)
![Kafka](https://img.shields.io/badge/Apache-Kafka-black)
![MySQL 9](https://img.shields.io/badge/MySQL-9-4479A1)

A digital bank built with **Java 25, Spring Boot 4 microservices, Kafka and React**. Customers can open accounts, send money, pay in by card and withdraw to other Nigerian banks. Staff have their own pages for fraud alerts, KYC, payouts and audits.

The hard part of a bank is not the screens. It is making sure that **money is never lost and never paid twice**, even when a request is repeated or a server stops halfway. Most of the work in this project is about that.

> **Portfolio project.** It is not a licensed bank and it does not handle real money. Card and bank payments use test mode or a simulator.

**[Live demo](#live-demo)** · **[Architecture](ARCHITECTURE.md)** · **[Database diagram (ERD)](docs/ERD.md)** · **[Run it](#run-it-on-your-computer)** · **[Tests](#tests)**

![Operations overview for a super admin](docs/images/operations-overview.png)

## Live demo

### **[elipay-demo.duckdns.org](https://elipay-demo.duckdns.org)**

Pick any login below. The password is the same for all of them: **`Demo-Bank-2026`**

| Sign in as | Email | What to try |
|---|---|---|
| Customer (Ada) | `ada@demo.elipay.example` | Send money, pay a bank, freeze the account |
| Customer (Bola) | `bola@demo.elipay.example` | See the money that Ada sent |
| Customer (Chidi) | `chidi@demo.elipay.example` | See a blocked account, stopped by the fraud check |
| Risk analyst | `risk@demo.elipay.example` | Review a stopped transfer |
| Compliance officer | `compliance@demo.elipay.example` | Approve an unblock request |
| Treasury officer | `treasury@demo.elipay.example` | Approve a large payout |
| Finance officer | `finance@demo.elipay.example` | Check that the ledger balances |
| Support agent | `support@demo.elipay.example` | Answer a ticket, look up a customer |
| Auditor | `auditor@demo.elipay.example` | See everything, change nothing |

The transfer PIN of the three customers is `1234`. Only Ada's email codes are shown, so use her for large transfers. The [demo guide](docs/DEMO.md) has a 3-minute tour.

Everybody shares these logins, so their passwords and PINs can't be changed. To try the full journey, click **Create an account**: use your real email, type the 6-digit code that we send you, and sign in. Your account stays, and you can reset your password by email. The demo staff logins can see your name and balance, but not your full email or phone number, and they can't change your account. The people and the money are made up. The super admin login is private.

### On your phone

**[Download the Android app (APK)](https://github.com/elijah571/digital-banking-system/releases/latest/download/elipay.apk)**, open it on the phone, and sign in with a customer login from the table. Android asks once to allow apps from outside the Play Store.

The [app](mobile/README.md) is made with React Native and Expo, for Android and iPhone. It uses the same API and has the same look.

![Five screens of the mobile app](docs/images/mobile.png)

### Run the demo yourself

[![Open in GitHub Codespaces](https://github.com/codespaces/badge.svg)](https://codespaces.new/elijah571/digital-banking-system)

Or on your computer, with only Docker:

```bash
cd bankend && ./scripts/demo.sh up     # then open http://localhost:8088
```

The logins are the same.

## What makes it interesting

| Problem | Solution |
|---|---|
| Balances must always add up | A **double-entry ledger** that cannot be edited. One service writes it, and database triggers protect it |
| A customer taps "Send" twice | **Idempotency keys** in MySQL. The second request gets the first answer, and no new money moves |
| A server stops in the middle of a transfer | Money is **held, then settled or refunded**. Recovery jobs finish the work, and one shared key makes a double finish impossible |
| The database saves, but Kafka is down | **Transactional outbox**: the event is saved with the change and sent later |
| The bank provider times out | The payout **waits and asks for the status**. It never sends again on a guess |
| The first payout provider fails | **Fallback from Flutterwave to Monnify**, only after Flutterwave confirms that it did not create the transfer |
| A stolen customer login | **Transfer PIN, fraud rules and email codes**. Three wrong codes return the money and block the account |
| A dishonest staff member | **Two-person approval** for manual credits, staff access, unblocking and large payouts |

## Architecture

```mermaid
flowchart TB
    user(["Customer or staff"]) --> web["React web app"] --> gw["API Gateway"]
    gw --> auth["auth<br/>login, staff roles"]
    gw --> tx["transaction<br/>transfers"]
    gw --> wallet["wallet<br/>PIN, deposits, payouts"]
    gw --> account["account<br/>LEDGER, KYC"]
    gw --> pay["payment<br/>providers"]
    tx --> account
    wallet --> account
    tx --> wallet
    wallet --> pay
    pay <--> ext[["Stripe, Flutterwave, Monnify"]]
    auth & tx & wallet & account & pay -.-> kafka{{"Kafka"}}
    kafka -.-> fraud["fraud detection"]
    kafka -.-> notify["notification"]
    classDef core fill:#d6a72a,stroke:#7a5c00,color:#111
    class account core
```

There are 8 services. Each one that stores permanent data has its own MySQL database and its own database user. Solid arrows are HTTP calls, and dotted arrows are events. This picture leaves out a few links. The full one, with step-by-step flows and design decisions, is in **[ARCHITECTURE.md](ARCHITECTURE.md)**.

### The ledger in one picture

```mermaid
erDiagram
    accounts |o--|| ledger_account : "keeps its money in"
    ledger_account ||--o{ journal_line : "is moved by"
    journal_entry ||--|{ journal_line : "is made of"
    journal_entry {
        varchar type "TRANSFER_HOLD, DEPOSIT_CREDIT..."
        varchar idempotency_key UK "the same key never moves money twice"
    }
    journal_line {
        enum direction "DEBIT or CREDIT"
        decimal amount
    }
    ledger_account {
        varchar code UK
        decimal balance
    }
    accounts {
        varchar account_number UK
        enum account_status
    }
```

All 36 tables are explained in the **[ERD](docs/ERD.md)**.

## Features

**Customers**
- Register, verify email, and open NGN accounts
- Send money to other customers, or to other banks with a name check first
- Pay in by card (Stripe) and withdraw to a bank account
- Set a transfer PIN, and confirm risky transfers with an email code
- Freeze their own account at once, for example after a stolen phone
- Send identity papers and a face video to raise account limits (encrypted, and deleted after the decision)
- Open a support ticket, and talk with the support team in the app
- See history and statements, and get a notice in the app (open, read, delete) and an email about every transaction and security alert

**Staff**
- Seven roles, each with its own home page: super admin, compliance, risk, treasury, finance, support and auditor
- Review fraud alerts, KYC documents and waiting payouts
- Answer support tickets. The customer gets the answer in the app and by email
- Create staff logins with an email invitation, and choose their role
- Ask for and approve sensitive actions with two people
- See ledger reconciliation and an audit log that cannot be edited

## Screenshots

| Review a fraud alert | Unblock an account with two people |
|---|---|
| ![A risk analyst marks a stopped transfer as fraud or safe](docs/images/risk-review.png) | ![A compliance officer approves a request made by a risk analyst](docs/images/approvals.png) |

![Customer transaction history with one stopped transfer](docs/images/customer-transactions.png)

*All people and accounts in the pictures are made up.*

## Technology

| Area | Tools |
|---|---|
| Backend | Java 25, Spring Boot 4, Spring Cloud Gateway, Spring Security, Spring Data JPA |
| Data | MySQL 9, Flyway, Redis 8 |
| Messages | Apache Kafka 4 |
| Frontend | React 18, Redux Toolkit Query, Tailwind CSS, Vite |
| Mobile app | React Native, Expo, Expo Router, Redux Toolkit Query |
| Payments | Stripe, Flutterwave, Monnify, and a built-in simulator |
| Tests | JUnit 5, Testcontainers, ArchUnit, and an end-to-end smoke test |
| Delivery | Docker Compose, GitHub Actions |

## Run it on your computer

You need **Docker with Compose v2**, **Node.js 20 or newer**, `openssl`, and about 6 GB of free memory. You do not need Java, because Docker builds the services.

**1. Make the settings file**

```bash
git clone https://github.com/elijah571/digital-banking-system.git
cd digital-banking-system/bankend
./scripts/generate-secrets.sh
```

This makes `.env` with new random keys. Open it and set these lines:

```dotenv
ADMIN_EMAIL=admin@example.com
ADMIN_PASSWORD=<a strong password>
SECOND_ADMIN_EMAIL=admin2@example.com
SECOND_ADMIN_PASSWORD=<a different strong password>
MAIL_LOG_ONLY=true
```

`MAIL_LOG_ONLY=true` writes emails to the log and does not send them. Use it only on your own computer.

**2. Start the backend** (the first build takes several minutes)

```bash
docker compose up -d --build --wait --wait-timeout 900
curl http://localhost:8080/actuator/health
```

**3. Start the website** in a second terminal

```bash
cd digital-banking-system/frontend
npm ci
npm run dev
```

Open **http://localhost:5173** and register, or log in as an admin.

**Where are the email links and codes?**

```bash
docker compose logs notification-service | grep "Email content" | tail -3
```

**Port 8080 or 6379 is already used?** Set `GATEWAY_PORT` or `REDIS_HOST_PORT` in `.env`. If you change the gateway port, start the website with `VITE_API_URL=http://localhost:<port> npm run dev`.

**Stop it:** `docker compose down` keeps your data. Adding `-v` deletes it.

### Optional: test card payments

Put your Stripe **test** keys in `.env`, and run:

```bash
stripe listen --forward-to localhost:8080/api/v1/payments/webhook
```

Copy the `whsec_...` value to `STRIPE_WEBHOOK_SECRET` and restart payment-service. Then start the website with `VITE_STRIPE_PUBLISHABLE_KEY` set, and pay with card `4242 4242 4242 4242`.

Bank payouts use the simulator, so they need no keys. The public demo also uses the Monnify sandbox ([docs/DEMO.md](docs/DEMO.md)). For real provider sandboxes, see [deploy.md](bankend/docs/deploy.md).

## Tests

There are more than **700 automated backend tests**. Many run against real MySQL, Kafka and Redis with Testcontainers. They cover repeated requests, parallel transfers, crashes between two steps, and staff permissions.

```bash
cd bankend
./scripts/build.sh --test      # every service (needs Docker and JDK 25)
./scripts/smoke-test.sh        # more than 200 checks against the running app
```

To try every endpoint by hand, use the [Postman collection](bankend/postman/README.md).

GitHub Actions runs both on every push and pull request.

## Project layout

```text
digital-banking-system/
├── ARCHITECTURE.md         How it works, and why
├── docs/ERD.md             Database diagrams
├── docs/DEMO.md            The public demo: how to run it, and a tour
├── frontend/               React app for customers and staff
├── mobile/                 Android and iPhone app for customers (Expo)
└── bankend/                The backend
    ├── API-GATEWAY/        The public door
    ├── auth-service/       Login and staff access
    ├── account-service/    Accounts, ledger, KYC
    ├── transaction-service/ Transfers and risk alerts
    ├── wallet-service/     PIN, deposits, payouts
    ├── payment-service/    Stripe, Flutterwave, Monnify
    ├── fraud-detection-service/
    ├── notification-service/
    ├── libs/banking-common/ Shared code
    ├── docs/               Events, deployment, OpenAPI
    ├── postman/            API collection
    └── scripts/            Secrets, build, smoke test
```

**API docs:** with the app running, open http://localhost:8080/swagger-ui.html, or read the [OpenAPI files](bankend/docs/openapi/).

## Known limits

- KYC documents are reviewed by a person. There is no automatic face match.
- Support tickets have text only, no files.
- The local setup has one Kafka broker and one MySQL server, so it is not highly available.
- The web app has no automated tests yet.

The full list is in [ARCHITECTURE.md](ARCHITECTURE.md#12-known-limits).

## Author

**Elijah Peter**, backend-focused full-stack engineer, Nigeria · [GitHub](https://github.com/elijah571)
