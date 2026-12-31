# ELI-PAY: Digital Banking System

[![CI](https://github.com/elijah571/digital-banking-system/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/elijah571/digital-banking-system/actions/workflows/ci.yml)
![Java 25](https://img.shields.io/badge/Java-25-orange)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4-6DB33F)
![Kafka 4](https://img.shields.io/badge/Apache%20Kafka-4-black)
![MySQL 9](https://img.shields.io/badge/MySQL-9-4479A1)
![React 18](https://img.shields.io/badge/React-18-61DAFB)
![React Native](https://img.shields.io/badge/React%20Native-Expo%2058-000020)
![AWS](https://img.shields.io/badge/AWS-EC2-FF9900)

A full digital bank: **8 Java microservices**, a **React website** for customers and staff, and a **React Native app** for customers. People can open an account, send money, pay in by card, withdraw to other Nigerian banks, verify their identity and talk to support. Seven kinds of staff watch over it.

The hard part of a bank is not the screens. It is making sure that **money is never lost and never paid twice**, even when a request is repeated or a server stops halfway. Most of the work in this project is about that.

### [Open the live demo](https://elipay-demo.duckdns.org) · [Download the Android app](https://github.com/elijah571/digital-banking-system/releases/latest/download/elipay.apk)

> **Portfolio project.** It is not a licensed bank, and no real money moves. Card and bank payments use test mode, a sandbox or a simulator. Everything else works for real: sign-up, emails, transfers, staff approvals and support.

![A customer's overview page](docs/images/customer-overview.png)

**Contents:** [Try it](#try-it) · [What it does](#what-it-does) · [Hard problems, solved](#hard-problems-solved) · [Architecture](#architecture) · [How the main operations work](#how-the-main-operations-work) · [Security](#security) · [Technology](#technology) · [Run it](#run-it-on-your-computer) · [API](#api) · [Tests](#tests) · [Delivery and hosting](#delivery-and-hosting) · [Project layout](#project-layout) · [Known limits](#known-limits)

## Try it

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

The transfer PIN of the three customers is `1234`. Only Ada's email codes are shown on the page, so use her for large transfers. The [demo guide](docs/DEMO.md) has a 3-minute tour.

**Use your own account:** click **Create an account**, enter your real email, and type the 6-digit code that we send you. Your account stays. The shared staff logins can see your name and balance, but not your full email or phone number, your support tickets or your identity papers, and they cannot change your account.

**On your phone:** [download the APK](https://github.com/elijah571/digital-banking-system/releases/latest/download/elipay.apk), open it, and allow the installation. The same logins work.

## What it does

### For customers

| Feature | What happens |
|---|---|
| **Account** | Sign up with a 6-digit email code, open a savings or current account, and see the balance and activity |
| **Send money** | To another customer at once, or to another bank after a check of the receiver's name. The name appears as soon as the account number is complete. Save a beneficiary with only the bank and the number |
| **Add money** | By card, with Stripe. Card details never touch our servers |
| **Withdraw** | To a bank account in the customer's own name |
| **Transfer PIN** | Protects every payment. An unusual transfer also needs a code from the email |
| **Freeze** | The customer can stop their own account at once, for example after a stolen phone |
| **Identity check** | Send a picture of a paper and a short face video. An approved upgrade raises the daily limit to ₦5,000,000 |
| **Support tickets** | Report a problem and talk with the support team in the app |
| **Notifications** | A notice in the app and an email about money and security. Open, read and delete them |
| **History** | Search, sort and page through transactions. Receipts are PDF files, and statements are PDF or CSV |

| Send money | Talk with support |
|---|---|
| ![The form to send money, with the daily limit](docs/images/transfer.png) | ![A support ticket with the answer of the bank](docs/images/help-ticket.png) |
| **Transaction history** | **Notifications** |
| ![All transactions of a customer](docs/images/customer-transactions.png) | ![Notices about money and support](docs/images/notifications.png) |

### On the phone

The [mobile app](mobile/README.md) is built with React Native and Expo for Android and iPhone. It uses the same API as the website, keeps the login in the secure storage of the phone, and never sends the same payment twice after a lost connection or a restart.

![Phone app: sign in, overview, send money, history](docs/images/mobile-1.png)

![Phone app: notifications, a support ticket, settings, menu](docs/images/mobile-2.png)

### For staff

Each role has its own home page and sees only what it needs. The gateway **and** every service check the permission.

| Role | Main work |
|---|---|
| **Super admin** | Everything, and creates staff logins with an email invitation |
| **Compliance officer** | Reviews identity papers, blocks and unblocks accounts |
| **Risk analyst** | Reviews transfers that the fraud check stopped |
| **Treasury approver** | Approves or rejects money that leaves the bank |
| **Finance and reconciliation** | Checks that the ledger balances |
| **Customer support** | Answers tickets and looks up customers |
| **Auditor** | Sees almost everything and changes nothing |

![Operations overview of a super admin](docs/images/operations-overview.png)

| Check identity papers | Approve a payout |
|---|---|
| ![A compliance officer opens a sample card and a face video](docs/images/kyc-review.png) | ![A treasury approver sees a waiting payout](docs/images/payout-queue.png) |
| **Review a stopped transfer** | **Answer a customer** |
| ![A risk analyst marks a stopped transfer as fraud or safe](docs/images/risk-review.png) | ![A support agent answers a ticket](docs/images/support-tickets.png) |
| **Unblock an account with two people** | **Audit log that nobody can edit** |
| ![A compliance officer approves a request made by a risk analyst](docs/images/approvals.png) | ![The list of everything that staff and services did](docs/images/audit-log.png) |

<details>
<summary>More pictures: risk alerts, staff and reconciliation</summary>

![The list of risk alerts](docs/images/risk-alerts.png)
![Staff logins and their roles](docs/images/staff.png)
![The ledger is balanced](docs/images/reconciliation.png)

</details>

*All people and accounts in the pictures are made up.*

## Hard problems, solved

| Problem | Solution |
|---|---|
| Balances must always add up | A **double-entry ledger** that cannot be edited. One service writes it, and database triggers protect it |
| A customer taps "Send" twice | **Idempotency keys** in MySQL. The second request gets the first answer, and no new money moves |
| The app closes before the answer comes | The key is **saved on the phone before the request**. The app opens with "Checking your last transfer" and has no send button until the bank answers |
| The first request arrives late | When the bank says "never received", it also **closes that key**, so the late request is refused |
| Ten copies of a request at the same moment | **Row locks and "first one wins" updates** in the database. One is paid, and the others get a clear answer |
| A customer freezes the account while money waits to go | The **ledger itself refuses** a new payment from a frozen account, and a code or a staff approval no longer sends the money |
| A server stops in the middle of a transfer | Money is **held, then settled or refunded**. Recovery jobs finish the work, and one shared key makes a double finish impossible |
| The database saves, but Kafka is down | **Transactional outbox**: the event is saved with the change and sent later |
| The bank provider times out | The payout **waits and asks for the status**. It never sends again on a guess |
| The first payout provider fails | **Fallback from Flutterwave to Monnify**. After a timeout, "not found" is not trusted at once, because the request may still arrive. The payout waits 5 minutes, and the other provider sends only when Flutterwave still does not know it |
| A card payment is taken back (a chargeback) | The money leaves the account again. **What was already spent becomes a debt**, the account is blocked, and the next money that arrives pays it |
| A stolen customer login | **Transfer PIN, fraud rules and email codes**. Three wrong codes return the money and block the account |
| A dishonest staff member | **Two-person approval** for manual credits, staff access, unblocking and large payouts |

## Architecture

```mermaid
flowchart TB
    web["React website<br/>customers and staff"] --> gw
    app["React Native app<br/>customers"] --> gw
    gw["<b>API Gateway</b><br/>login, roles, rate limits"]

    gw --> auth["auth<br/>users, staff roles"]
    gw --> tx["transaction<br/>transfers, risk alerts"]
    gw --> wallet["wallet<br/>PIN, deposits, payouts"]
    gw --> account["account<br/>LEDGER, identity checks"]
    gw --> pay["payment<br/>providers, webhooks"]
    gw --> notify["notification<br/>notices, emails, tickets"]

    tx --> account
    wallet --> account
    tx --> wallet
    wallet --> pay
    wallet --> fraud["fraud detection<br/>rules"]
    pay <--> ext[["Stripe, Flutterwave, Monnify"]]
    notify --> mail[["Email"]]

    auth & tx & wallet & account & pay -.-> kafka{{"Kafka events"}}
    kafka -.-> fraud
    kafka -.-> notify

    classDef core fill:#d6a72a,stroke:#7a5c00,color:#111
    class account core
```

Solid arrows are HTTP calls, used when the answer is needed now. Dotted arrows are Kafka events, for work that can happen a moment later.

| Service | Its job | Its data |
|---|---|---|
| **API-GATEWAY** | The only public door. Checks the login, the role and the request rate | Redis |
| **auth-service** | Sign-up, login, refresh tokens, email codes, staff access | MySQL, Redis |
| **account-service** | Accounts, the double-entry **ledger**, statements, identity checks, reconciliation | MySQL |
| **transaction-service** | Transfers between customers, security codes, risk alerts | MySQL, Redis |
| **wallet-service** | Transfer PIN, card deposits, withdrawals, transfers to other banks, limits, beneficiaries | MySQL, Redis |
| **payment-service** | Stripe, Flutterwave and Monnify, their signed webhooks, the payout queue | MySQL |
| **fraud-detection-service** | Rules for speed, unusual amounts and emptying an account | Redis |
| **notification-service** | Notices in the app, emails, support tickets | MySQL, Redis |

**Each service owns its data.** Six services have their own MySQL database and their own database user, with 41 tables in all. Redis holds only data that may disappear, and no money record depends on it.

Every step, every payout state and the reasons behind the design are in **[ARCHITECTURE.md](ARCHITECTURE.md)**. All tables are in the **[ERD](docs/ERD.md)**.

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

Each movement is one journal entry with at least two lines, and its debits equal its credits. Only one class in the whole system may write it, and database triggers stop everybody from editing it. A job adds up the whole journal every hour and compares it with the balances.

## How the main operations work

### A transfer between two customers

```mermaid
sequenceDiagram
    actor S as Sender
    participant T as transaction
    participant W as wallet
    participant L as account (ledger)
    participant F as fraud detection
    S->>T: amount, PIN, idempotency key
    T->>W: is the PIN right?
    T->>L: hold the money
    T-->>S: accepted
    T-)F: event: check this transfer
    alt looks normal
        F-)T: clean
        T->>L: settle: the receiver gets it
    else looks unusual
        F-)T: ask for a code
        T-)S: 6-digit code by email
        S->>T: the code
        T->>L: settle, or refund after 3 wrong codes
    end
    T-)S: notice and email
```

A settle and a refund use the **same** key in the ledger, which accepts a key only once. So a transfer can never be both paid and returned.

### Other operations, step by step

| Operation | Steps |
|---|---|
| **Sign up** | Register → 6-digit code by email (10 minutes, 5 tries) → sign in → open an account → set a PIN |
| **Card deposit** | Start the deposit → pay at Stripe → Stripe sends a signed webhook → it is applied once → the ledger credits the customer |
| **Withdrawal** | Name check, PIN and daily limit → hold the money → fraud check → from ₦100,000 a treasury approver must agree → send to the provider → ask for the real status → settle or refund |
| **Identity check** | Send the paper and the video → encrypted in the database → a compliance officer opens them (recorded in the audit log) → approve, or reject with a reason → the papers are deleted |
| **Support ticket** | The customer writes → staff get an email → the first answer assigns the ticket → the customer gets a notice and an email → a new message opens a closed ticket again |
| **New staff** | A super admin enters name, email and role → a second super admin approves → the person gets a link and chooses a password |
| **Blocked account** | Three wrong codes, a freeze or staff can block it at once → opening it needs two different people |

## Security

| Area | What is done |
|---|---|
| **Passwords and PINs** | BCrypt (cost 12) for passwords. Argon2id with a secret pepper for PINs, with locks from 30 minutes to 24 hours |
| **Login** | A 15-minute access token. The refresh token works once and only its hash is saved. Using an old one again closes every session |
| **Password guessing** | 10 wrong tries for one email from one address, and 50 from everywhere, in 15 minutes. The answer is the same for an unknown email |
| **The public door** | Each visitor has an own limit. Big requests are refused at once, and a Content-Security-Policy lets only our code and Stripe's run |
| **The books** | Every hour: each entry balances, no customer is below zero, and no money is stuck on its way. The database also refuses a customer balance below zero |
| **Staff** | Role permissions, checked twice. Manual credits, staff access, unblocking and large payouts need two people |
| **Identity papers** | AES-256-GCM encryption, and each paper is tied to its owner. Every opening is recorded. Deleted after the decision |
| **Between services** | Each service signs short tokens with its own private key. The receiver has a list of who may call what |
| **Webhooks** | The signature is checked first, and the provider is asked for the real status before money moves |
| **Audit** | Database triggers stop anybody from changing or deleting audit rows and ledger entries |
| **Secrets** | Every service refuses to start with a missing, weak or repeated secret |

## Technology

| Area | Tools |
|---|---|
| **Backend** | Java 25, Spring Boot 4, Spring Cloud Gateway, Spring Security, Spring Data JPA, Maven |
| **Data** | MySQL 9 with Flyway, Redis 8 |
| **Messages** | Apache Kafka 4, transactional outbox |
| **Website** | React 18, Redux Toolkit and RTK Query, Tailwind CSS, Vite |
| **Mobile app** | React Native, Expo SDK 58, Expo Router, Redux Toolkit Query, EAS Build |
| **Payments** | Stripe, Flutterwave, Monnify, and a built-in simulator |
| **Tests** | JUnit 5, Mockito, Testcontainers, ArchUnit, Jest, and an end-to-end smoke test |
| **Delivery** | Docker Compose, GitHub Actions, AWS EC2, Caddy with automatic HTTPS |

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

### Main settings

| Setting | Meaning | Default |
|---|---|---|
| `WITHDRAWAL_MIN`, `WITHDRAWAL_MAX` | Smallest and largest payout | ₦1,000 and ₦1,000,000 |
| `WITHDRAWAL_APPROVAL_THRESHOLD` | From this amount, staff must approve | ₦100,000 |
| `CARD_DEPOSIT_MIN` | Smallest card deposit | ₦20,000 |
| `ACCOUNT_VERIFIED_DAILY_LIMIT` | Daily limit after an upgrade | ₦5,000,000 |
| `PAYOUT_PROVIDER` | `simulator`, `flutterwave` or `monnify` | `simulator` |
| `KYC_ENCRYPTION_KEY` | Locks the identity papers. Made by the script. Keep it with your backups | none |

Every setting is explained in [.env.example](bankend/.env.example) and [deploy.md](bankend/docs/deploy.md).

## API

All calls go through the gateway, under `/api/v1`. Money requests carry an `Idempotency-Key` header, and errors use the same JSON format everywhere.

| Area | Examples |
|---|---|
| Login | `POST /auth/register`, `POST /auth/verify-email`, `POST /auth/login`, `POST /auth/refresh` |
| Accounts | `POST /accounts/create`, `GET /accounts/me`, `GET /accounts/{number}/statement`, `POST /accounts/me/freeze` |
| Transfers | `POST /transfers/name-enquiry`, `POST /transactions`, `POST /transactions/{id}/verify` |
| Wallet | `POST /wallet/deposits`, `POST /wallet/withdrawals`, `POST /wallet/withdrawals/attempts/settle`, `PUT /wallet/pin`, `GET /wallet/limits` |
| Support and notices | `POST /support/tickets`, `POST /support/tickets/{id}/messages`, `GET /notifications` |
| Staff | `GET /admin/payouts`, `GET /transactions/risk-alerts`, `GET /admin/ledger/reconciliation`, `POST /users/staff` |

With the app running, open **http://localhost:8080/swagger-ui.html**. There are also [OpenAPI files](bankend/docs/openapi/) and a [Postman collection](bankend/postman/README.md).

## Tests

There are more than **900 automated backend tests**. Many run against real MySQL, Kafka and Redis with Testcontainers. They cover repeated requests, parallel transfers, crashes between two steps, and staff permissions.

```bash
cd bankend
./scripts/build.sh --test      # every service (needs Docker and JDK 25)
./scripts/smoke-test.sh        # more than 200 checks against the running app
cd ../mobile && npm test       # money and login code of the phone app
```

## Delivery and hosting

```mermaid
flowchart LR
    pr["Pull request"] --> ci["GitHub Actions<br/>tests of 8 services and the app,<br/>then the whole system"]
    ci -->|green| main["main branch"]
    main --> ec2
    subgraph aws["AWS EC2 server"]
        ec2["Looks for new code<br/>every 5 minutes"] --> bak["Saves a backup"] --> up["Builds and starts it"]
        up --> caddy["Caddy: HTTPS, website, API"]
    end
```

- **Only tested code goes live.** The server installs a new version of `main` only when every GitHub test passed.
- **GitHub has no key of the server.** The server asks GitHub, so port 22 stays closed for the world.
- **Data is safe.** A backup is made before each update and every night. Flyway changes the tables.
- **One public door.** The databases, Kafka and the services have no open port.

How to run your own copy is in the [demo guide](docs/DEMO.md).

## Project layout

```text
digital-banking-system/
├── ARCHITECTURE.md          How it works, and why
├── docs/                    Database diagrams, demo guide, pictures
├── frontend/                React website for customers and staff
├── mobile/                  React Native app for Android and iPhone
├── .github/workflows/       Tests, release and rollback
└── bankend/                 The backend
    ├── API-GATEWAY/
    ├── auth-service/
    ├── account-service/     The ledger is here
    ├── transaction-service/
    ├── wallet-service/
    ├── payment-service/
    ├── fraud-detection-service/
    ├── notification-service/
    ├── libs/banking-common/ Shared code: money, permissions, tokens, events
    ├── demo/                The public demo
    ├── docs/                Events, deployment, OpenAPI
    ├── postman/             API collection
    └── scripts/             Secrets, build, smoke test, demo server
```

## Known limits

- The public demo runs on one server, with one Kafka broker and one MySQL. It is not highly available.
- Identity papers are checked by a person. There is no automatic face match.
- Support tickets have text only, no files.
- In the phone app, identity papers are sent through the website.
- The website has no automated tests yet.
- Stripe's own fee for a chargeback is not booked.

The full list is in [ARCHITECTURE.md](ARCHITECTURE.md#12-known-limits).

## Author

**Elijah Peter**, full-stack and mobile software engineer, Nigeria · [GitHub](https://github.com/elijah571) · [LinkedIn](https://linkedin.com/in/elijah-peter-111bb7278) · [Portfolio](https://my-portfolio-4zei.vercel.app)
