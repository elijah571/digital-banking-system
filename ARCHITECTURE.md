# Architecture

How ELI-PAY is built, why it is built that way, and what it does not do yet. To run the project, see the [README](README.md). For the tables, see the [ERD](docs/ERD.md).

**Contents**

1. [Goals](#1-goals)
2. [The system at a glance](#2-the-system-at-a-glance)
3. [Services](#3-services)
4. [How money stays correct](#4-how-money-stays-correct)
5. [Main flows](#5-main-flows)
6. [Events](#6-events)
7. [Security](#7-security)
8. [Staff roles and two-person approval](#8-staff-roles-and-two-person-approval)
9. [When something fails](#9-when-something-fails)
10. [Deployment](#10-deployment)
11. [Design decisions](#11-design-decisions)
12. [Known limits](#12-known-limits)

---

## 1. Goals

1. **Money is never lost, and never paid twice.** This must hold when requests are repeated, when two happen at once, and when a service stops halfway.
2. **Every naira can be explained.** Each balance change has a journal entry that nobody can edit.
3. **One person alone cannot do a dangerous staff action.**
4. **Each service owns its data** and can be built, tested and deployed alone.

**Out of scope:** currencies other than NGN, and running in many regions.

## 2. The system at a glance

```mermaid
flowchart TB
    user(["Customer or staff"]) --> web["React website"]
    user --> app["React Native app<br/>customers only"]
    app -->|"HTTPS, JWT"| gw
    web -->|"HTTPS, JWT"| gw["API Gateway :8080<br/>login check, roles, rate limits"]

    gw --> auth["auth-service :8083<br/>users, login, staff roles"]
    gw --> tx["transaction-service :8082<br/>transfers, risk alerts"]
    gw --> wallet["wallet-service :8087<br/>PIN, deposits, payouts"]
    gw --> account["account-service :8081<br/>accounts, KYC, LEDGER"]
    gw --> pay["payment-service :8085<br/>payment providers"]
    gw --> notify

    tx -->|"hold, settle, refund"| account
    wallet -->|"hold, settle, refund"| account
    tx -->|"check PIN, send to other banks"| wallet
    wallet -->|"card payments, payouts"| pay
    wallet -->|"is this payout risky?"| fraud["fraud-detection-service :8084"]
    fraud -->|"read balance"| account

    pay <--> ext[["Stripe, Flutterwave, Monnify"]]
    notify["notification-service :8086<br/>notices, emails, support tickets"] --> mail[["Email (SMTP)"]]

    auth & tx & wallet & account & pay -.->|"events"| kafka{{"Kafka"}}
    kafka -.-> fraud
    kafka -.-> notify

    classDef core fill:#d6a72a,stroke:#7a5c00,color:#111
    classDef ext fill:#eeeeee,stroke:#888888,color:#111
    class account core
    class ext,mail ext
```

- **Solid arrows** are direct HTTP calls. They are used when the answer is needed now.
- **Dotted arrows** are Kafka events. They are used for work that can happen a moment later. To keep the picture clear, it shows only fraud and notification as readers. [Section 6](#6-events) has every topic.
- **account-service** (gold) holds the ledger. It is the only service that can change a balance.

### Where data lives

```mermaid
flowchart LR
    auth["auth-service"] --> d1[("auth_db")]
    account["account-service"] --> d2[("account_db")]
    tx["transaction-service"] --> d3[("transaction_db")]
    wallet["wallet-service"] --> d4[("wallet_db")]
    pay["payment-service"] --> d5[("payment_db")]
    notify["notification-service"] --> d6[("notification_db")]
    short["gateway, auth, transaction,<br/>wallet, fraud, notification"] --> r[("Redis<br/>short-lived data only")]
```

The databases share one MySQL server, but each service has its own database and its own user. That user cannot open another service's database.

Redis holds only data that may disappear: rate limits, hashed codes, fraud counters and sent-email markers. **No money record depends on Redis.** Idempotency keys and ledger entries are in MySQL.

## 3. Services

| Service | Port | Owns | Data |
|---|---|---|---|
| `API-GATEWAY` | 8080 | The only public door: checks the login and role, limits request rates, handles CORS and CSRF | Redis |
| `auth-service` | 8083 | Users, passwords, login and refresh tokens, email verification, staff access | MySQL, Redis |
| `account-service` | 8081 | Accounts, the double-entry ledger, statements, KYC review, blocking and unblocking, reconciliation | MySQL |
| `transaction-service` | 8082 | Transfers between customers, security codes, risk alerts | MySQL, Redis |
| `wallet-service` | 8087 | Transfer PIN, card deposits, withdrawals, transfers to other banks, daily limits | MySQL, Redis |
| `payment-service` | 8085 | Stripe, Flutterwave and Monnify, their signed webhooks, and the payout queue | MySQL |
| `fraud-detection-service` | 8084 | Fraud rules for transfers and payouts | Redis |
| `notification-service` | 8086 | Notices in the app, emails, security codes, support tickets | MySQL, Redis |
| `banking-common` | – | Shared library: money type, permissions, service tokens, event format | – |

Each service has the same layers: `controller → service → repository`. ArchUnit tests check important boundaries, such as the rule that only one class may write to the ledger.

## 4. How money stays correct

### 4.1 One ledger, one writer

Every movement is a **journal entry** with at least two lines, and its debits equal its credits. Only `LedgerPostingService` in account-service writes the journal and the ledger balances. The other services ask it to post.

One posting is one database transaction:

1. Check the request: every amount is above zero, and debits equal credits.
2. Lock the ledger accounts, always in ascending id order, so two postings cannot wait for each other forever.
3. Look for the idempotency key **while holding the locks**. If the key exists, return the first entry and move nothing.
4. Check that no customer goes below zero.
5. Save the entry and its lines, and update the balances.

### 4.2 Hold first, settle later

Money does not jump straight to the receiver. It waits in a bank-owned account until the outcome is known.

```mermaid
flowchart LR
    A["Sender's wallet"] -->|"1. hold"| B["TRANSFER_IN_FLIGHT"]
    B -->|"2a. settle"| C["Receiver's wallet"]
    B -->|"2b. refund"| A
```

Settle and refund use the **same** idempotency key, `tx-<id>-final`. The ledger accepts that key once, so a transfer cannot be both settled and refunded. Payouts work the same way, with `PAYOUT_PAYABLE` as the waiting account.

### 4.3 The same request twice

Money requests carry an `Idempotency-Key` header. The first answer is saved in MySQL. A retry with the same key gets that answer, and a different request with the same key is refused.

**When the answer is lost.** The app and the website save the key before they send, and ask `POST /api/v1/transactions/attempts/settle` (or `/api/v1/wallet/withdrawals/attempts/settle`) with that key, also after a restart. There is no send button until the answer is clear:

| Answer | Meaning |
|---|---|
| `ACCEPTED` | The bank has the payment. The answer has its id, and the app follows it |
| `REFUSED` | The bank said no, and no money moved |
| `PROCESSING` | The first request is still running. Ask again |
| `NEVER_RECEIVED` | Nothing happened, and the key is now closed. If the first request was only slow, it is refused when it arrives |

For a transfer to another bank, transaction-service closes its own key first and then asks wallet-service, because the payout can exist there although the answer between the two services was lost. If wallet-service cannot answer, the result is an error and never "nothing happened".

### 4.4 No event is lost

A service saves its change and its event in **one** database transaction (the *transactional outbox*). A small job then sends the event to Kafka and marks it sent only after Kafka confirms. An event can arrive twice, so readers must be safe to repeat. The readers that change money or payout state remember each event id, or check the current state first.

### 4.5 Trust, then check every hour

A job runs every hour. It adds up the whole journal and compares it with the saved balances. Any difference raises an alert.

## 5. Main flows

### 5.1 Login

```mermaid
sequenceDiagram
    actor U as Customer
    participant G as API Gateway
    participant A as auth-service
    participant D as auth_db
    U->>G: email and password
    G->>G: rate limit for this IP address
    G->>A: forward
    A->>D: find user, compare BCrypt hash
    A->>D: save the hash of a new refresh token
    A-->>U: access token (15 minutes)
    A-->>U: refresh token in an HttpOnly cookie
    Note over U,A: Each refresh token works once. Refreshing gives a new one.
```

### 5.2 Transfer between two customers

```mermaid
sequenceDiagram
    actor S as Sender
    participant T as transaction-service
    participant W as wallet-service
    participant L as account-service (ledger)
    participant K as Kafka
    participant F as fraud-detection
    S->>T: transfer, PIN, idempotency key
    T->>W: is the PIN right?
    W-->>T: yes
    T->>T: save transfer + event together
    T->>L: hold: sender → TRANSFER_IN_FLIGHT
    T-->>S: accepted (PROCESSING)
    T->>K: transaction.initiated
    K->>F: check it
    alt looks normal
        F->>K: fraud.check.clean
        K->>T: continue
        T->>L: settle: TRANSFER_IN_FLIGHT → receiver
        Note over T: COMPLETED
    else looks risky
        F->>K: transaction.verification.required
        K->>T: ask for a code
        T->>K: notification.otp (email, 5 minutes)
        S->>T: enter the code
        alt right code
            T->>L: settle
            Note over T: COMPLETED
        else three wrong codes
            T->>L: refund the sender
            T->>K: fraud.detected
            K->>L: block the account
            Note over T: FLAGGED
        else no code in time
            T->>L: refund the sender
            Note over T: EXPIRED
        end
    end
```

**Fraud rules** (the first match decides): more than 5 transactions in 60 seconds, an amount above 5 times the usual amount, or an amount above 90% of the balance.

### 5.3 Card deposit

```mermaid
sequenceDiagram
    actor C as Customer
    participant W as wallet-service
    participant P as payment-service
    participant S as Stripe
    participant K as Kafka
    participant L as account-service (ledger)
    C->>W: deposit, idempotency key
    W->>P: create a payment
    P->>S: PaymentIntent
    W-->>C: client secret
    C->>S: card details (never touch our servers)
    S->>P: signed webhook
    P->>P: check signature, save event once
    P->>K: payment.intent.succeeded
    K->>W: apply it once
    W->>L: PROVIDER_CLEARING:STRIPE → customer
```

If the money received does not match the deposit, it goes to a suspense account or a review list. It is never lost and never guessed.

### 5.4 Bank payout (withdrawal or transfer to another bank)

```mermaid
flowchart TD
    A["Request: PIN, name check, daily limit"] --> B["Hold the money and the fee"]
    B --> C{"Fraud check clean<br/>and below the limit?"}
    C -->|"no, or no answer"| D["Wait for staff approval"]
    D -->|"rejected, cancelled or expired"| R["Refund the customer"]
    D -->|"approved by someone else"| E["Send to the provider"]
    C -->|yes| E
    E --> G{"Ask the provider:<br/>was it paid?"}
    G -->|yes| H["Settle: COMPLETED"]
    G -->|no| R
    G -->|"not sure"| I["Keep the hold and ask again,<br/>or send to manual review"]
    I --> G
```

A webhook from a provider is only a **hint**. The system asks the provider for the real status, and checks the reference, amount and currency before money moves.

**Two providers, no double payment.** With `PAYOUT_PROVIDER=flutterwave`, Flutterwave is tried first. Monnify is used only after Flutterwave confirms that it did **not** create the transfer. If the answer is unclear, the payout waits: "not found" one second after a timeout proves nothing, because the request may still be on its way. After 5 minutes Flutterwave is asked again, and only a second "not found" lets Monnify send. A payout that moved to Monnify never goes back. `PAYOUT_PROVIDER=monnify` uses Monnify alone, and `simulator` (the default) needs no keys.

**All payout states**

```mermaid
stateDiagram-v2
    direction LR
    [*] --> REQUESTED
    REQUESTED --> APPROVED
    REQUESTED --> PENDING_APPROVAL
    REQUESTED --> FAILED
    PENDING_APPROVAL --> APPROVED
    PENDING_APPROVAL --> REJECTED
    PENDING_APPROVAL --> CANCELLED
    PENDING_APPROVAL --> EXPIRED
    state "With the provider" as P {
        PENDING_PROVIDER
        PROCESSING
        AMBIGUOUS
        REQUIRES_MANUAL_REVIEW
    }
    APPROVED --> P
    P --> COMPLETED
    P --> FAILED
    P --> REVERSED
    COMPLETED --> REVERSED
```

One class holds the list of allowed moves (`OutboundPayoutStateMachine`). Any other move is refused.

## 6. Events

| Topic | From | To | Why |
|---|---|---|---|
| `transaction.initiated` | transaction | fraud | Check a transfer |
| `fraud.check.clean`, `transaction.verification.required` | fraud | transaction | The result of the check |
| `fraud.detected` | transaction | account, notification | Block the account and tell the customer |
| `notification.otp` | transaction | notification | Email a security code |
| `transaction.completed`, `transaction.refunded` | transaction | notification | Tell the customer |
| `payment.intent.succeeded`, `payment.intent.failed` | payment | wallet | The result of a card payment |
| `payout.requested` | wallet | payment | Send money to a bank (Flutterwave mode) |
| `payment.payout.*` | payment | wallet | Check a payout's status now |
| `wallet.deposit.*`, `wallet.payout.*`, `wallet.pin.changed` | wallet | notification | Tell the customer |
| `auth.*` | auth | notification | Verification, reset and password emails |

The message format and delivery rules are in [events.md](bankend/docs/events.md).

## 7. Security

| Area | What is done |
|---|---|
| Passwords | BCrypt, cost 12 |
| Transfer PIN | Argon2id with a secret pepper, and longer locks after repeated wrong PINs |
| Login tokens | The access token lasts 15 minutes. The refresh token works once, is in an HttpOnly cookie, and only its hash is saved. Using an old one again closes every session |
| Password guessing | auth-service counts before it compares: 10 tries for one email from one address, 50 from everywhere, in 15 minutes |
| Visitor address | Only behind our own web server (`TRUST_FORWARDED_FOR`), the last `X-Forwarded-For` value is used for the limits. What a visitor writes there is ignored |
| Freeze | The ledger checks the paying account under a lock before each hold. The code check and the staff approval of a payout check it again |
| Browser | Content-Security-Policy, HSTS, Permissions-Policy, no frames. Requests above 256 KB are refused, except identity papers |
| Security codes | Only a keyed hash is saved. 5 minutes, 3 tries |
| Between services | Each calling service signs short-lived tokens with **its own private key**. The receiver has the public key and a list of who may call each endpoint |
| Ledger | Only transaction-service and wallet-service may post |
| Database | One user for each service, with access to one database |
| Webhooks | The signature is checked before anything is saved |
| Identity papers | AES-256-GCM in the database, tied to the owner and the field. Every opening is in the audit log, and the papers are deleted with the decision |
| Secrets | Each service refuses to start with a missing, weak, repeated or placeholder secret |
| Audit | Triggers stop anyone from changing or deleting audit rows |
| Production | Only the gateway is public, and Swagger is off |

## 8. Staff roles and two-person approval

Permissions are checked at the gateway **and** again in each service. The web app hides pages that a role cannot use, but hiding a page is not the protection.

| Role | Main job |
|---|---|
| Super admin | Everything, including staff access |
| Compliance officer | KYC review, blocking and unblocking accounts |
| Risk analyst | Review risk alerts, blocking and unblocking accounts |
| Treasury approver | Approve or reject bank payouts |
| Finance and reconciliation | Ledger and reconciliation reports |
| Customer support | Answer support tickets, look at customers, accounts and transactions |
| Auditor | Look at everything except staff management, and change nothing |

These actions need **two different people**:

| Action | Who approves |
|---|---|
| Credit or debit an account by hand | A second super admin |
| Give or change staff access | A second super admin |
| Unblock an account | A second person allowed to freeze accounts |
| A payout that is large or looks risky | Treasury approver or super admin, never the customer who asked |

A customer can freeze their own account, but cannot open it again.

Dangerous power is hard to **give** but easy to **take away**: blocking an account or removing staff access works at once.

## 9. When something fails

| Problem | What happens |
|---|---|
| A service stops after saving a transfer but before the hold | A job posts the hold again with the same key |
| The fraud check never answers a transfer | The question is asked again, with longer waits |
| The fraud check never answers a payout | A person must approve it |
| The customer never enters the code | The transfer expires and the money goes back |
| Kafka is down | Events wait in the outbox |
| A provider times out while sending money | The payout keeps its hold, and the provider is asked for the status |
| A refund fails halfway | The payout is marked `release_pending`, and a job finishes it |
| The bank returns money after success | A reversal entry gives back the amount and the fee |

## 10. Deployment

```mermaid
flowchart LR
    dev["Push or pull request"] --> t["CI: tests for 8 services"]
    t --> e["CI: start everything,<br/>run the smoke test"]
    e -->|"main is green"| aws["Demo server on AWS EC2:<br/>backup, build, start"]
    rel["Publish a GitHub release"] --> st["Staging"] --> pr["Production"]
```

- **Public demo:** the EC2 server looks at `main` every 5 minutes (`demo.sh update`). It installs a commit only when all GitHub tests passed, after a backup. See [DEMO.md](docs/DEMO.md).
- **Local:** `compose.yaml` runs all services with MySQL, Redis and Kafka.
- **Production:** `compose.prod.yaml` expects managed MySQL, Redis and Kafka with TLS. The deploy jobs skip themselves until a server is configured.
- **Database changes:** Flyway runs them at start. Hibernate only checks the schema.
- **Rollback:** the rollback workflow keeps the gateway closed until the ledger is reconciled.

Details are in [deploy.md](bankend/docs/deploy.md).

## 11. Design decisions

### One service writes the ledger

- **Why:** many services move money, but the rules for locking, balance and repeats must be in one place.
- **Cost:** every movement needs a network call, and no money moves while account-service is down.

### Outbox instead of a distributed transaction

- **Why:** a database and Kafka cannot be saved together in one step. Saving the event next to the change removes the gap.
- **Cost:** events arrive about a second later and may arrive twice, so readers must be safe to repeat.

### A database for each service

- **Why:** a service can change its own tables without breaking others, and a stolen password opens only one database.
- **Cost:** there are no joins or foreign keys across services. Links are ids that the code checks.

### When not sure, wait

- **Why:** with money, a late payment is better than a double payment. An unclear provider answer never causes a second send.
- **Cost:** some payouts wait longer, and a few need a person.

## 12. Known limits

- After a chargeback the customer's debt is collected from money that arrives later. Stripe's own dispute fee is not booked.
- This is a portfolio project. It has no banking licence and has never handled real money.
- The local setup has one Kafka broker and one MySQL server, so it is not highly available.
- In the phone app, identity papers are sent through the website, and support tickets have no files.
- KYC documents are reviewed by a person. There is no automatic face match or sanctions check.
- There is no central tracing or metrics dashboard yet. Each request has an id that follows it through the logs.
- The backend has automated tests. The web app does not have any yet.
