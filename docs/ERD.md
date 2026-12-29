# Entity relationship diagram (ERD)

These diagrams come from the real schema: every Flyway migration was run on MySQL 9.7, and the tables were read back from the database.

**How to read them**

- Each service has **its own database and its own MySQL user**. No service can read another service's tables.
- A **solid line** is a real foreign key in the database.
- A **dotted line**, or the note `no FK, id only`, is a link that the code keeps. A foreign key cannot cross two databases, so the services store an id and check it through an API.
- Money is always `decimal`, never `float` or `double`.

**Contents:** [Big picture](#1-the-big-picture) · [auth_db](#2-auth_db) · [account_db: ledger](#3-account_db-the-ledger) · [account_db: reviews and approvals](#4-account_db-reviews-and-approvals) · [transaction_db](#5-transaction_db) · [wallet_db](#6-wallet_db) · [payment_db](#7-payment_db) · [Support tables](#8-support-tables) · [Rules kept by the database](#9-rules-kept-by-the-database)

---

## 1. The big picture

The main tables, and how they connect across services. Only the key columns are shown.

```mermaid
erDiagram
    users ||--o{ auth_tokens : "has"
    users ||..o{ accounts : "owns"
    users ||..o| pin_credential : "sets"
    users ||..o| account_verification : "proves identity in"
    accounts |o--|| ledger_account : "keeps its money in"
    ledger_account ||--o{ journal_line : "is moved by"
    journal_entry ||--|{ journal_line : "is made of"
    accounts ||..o{ transactions : "sends and receives"
    accounts ||..o{ deposit : "is funded by"
    accounts ||..o{ outbound_payout : "pays out with"
    accounts ||..o{ account_unblock_request : "is unblocked by"
    transactions ||..o| transaction_risk_review : "is reviewed in"
    outbound_payout ||..o| payout_dispatch : "is sent by"

    users {
        varchar id PK
        varchar email UK
        enum role
    }
    auth_tokens {
        varchar id PK
        varchar user_id FK
        varchar token_hash UK
        enum type
    }
    accounts {
        varchar id PK
        varchar owner_id "users.id"
        varchar account_number UK
        enum account_status
        bigint ledger_account_id FK, UK
    }
    ledger_account {
        bigint id PK
        varchar code UK
        enum type
        decimal balance
    }
    journal_entry {
        bigint id PK
        varchar type
        varchar idempotency_key UK
    }
    journal_line {
        bigint id PK
        bigint entry_id FK
        bigint ledger_account_id FK
        enum direction
        decimal amount
    }
    transactions {
        varchar id PK
        varchar sender_account_number
        varchar receiver_account_number
        decimal amount
        enum status
    }
    transaction_risk_review {
        varchar transaction_id PK
        enum outcome
    }
    pin_credential {
        varchar user_id PK
        varchar pin_hash
    }
    deposit {
        varchar id PK
        varchar account_number
        varchar payment_intent_id
        varchar status
    }
    outbound_payout {
        bigint id PK
        varchar account_number
        decimal amount
        varchar state
    }
    payout_dispatch {
        varchar payout_key PK
        varchar active_provider
        varchar state
    }
    account_verification {
        varchar owner_id PK
        varchar identity_status
    }
    account_unblock_request {
        bigint id PK
        varchar account_number
        varchar requested_by
        varchar decided_by
        enum status
    }
```

| Database | Owner | Main tables |
|---|---|---|
| `auth_db` | auth-service | `users`, `auth_tokens`, `staff_access_request` |
| `account_db` | account-service | `accounts`, `ledger_account`, `journal_entry`, `journal_line`, reviews and approvals |
| `transaction_db` | transaction-service | `transactions`, `transaction_risk_review` |
| `wallet_db` | wallet-service | `pin_credential`, `deposit`, `outbound_payout`, `outbound_daily_usage`, `name_enquiry`, `beneficiary` |
| `payment_db` | payment-service | `payout_dispatch`, `payments` |
| `notification_db` | notification-service | `notification`: one row for each person and event, what the bell shows. `support_ticket` and its `support_message` rows: the talks with the support team. |
| `fraud_detection_db` | fraud-detection-service | No tables. Its short-lived state is in Redis. |

---

## 2. auth_db

```mermaid
erDiagram
    users ||--o{ auth_tokens : "has"
    users ||--o{ staff_access_request : "is the subject of"
    users {
        varchar id PK
        datetime created_at
        varchar email UK
        bit email_verified
        bit enabled
        varchar full_name
        varchar password_hash
        enum role
        datetime updated_at
    }
    auth_tokens {
        varchar id PK
        datetime created_at
        datetime expires_at
        varchar token_hash UK
        enum type
        datetime used_at "nullable"
        varchar user_id FK
    }
    staff_access_request {
        bigint id PK
        varchar user_id FK
        varchar previous_role
        bit previous_enabled
        varchar requested_role
        bit requested_enabled
        varchar requested_by
        datetime created_at
        datetime expires_at
        enum status
        varchar decided_by "nullable"
        datetime decided_at "nullable"
    }
```

- `auth_tokens` stores only the **hash** of a refresh, email or password-reset token, never the token.
- `staff_access_request` holds a role change until a second super admin approves it.

## 3. account_db: the ledger

This is the heart of the system. A balance never changes on its own. It changes because a journal entry moved money from one ledger account to another.

```mermaid
erDiagram
    ledger_account ||--o| accounts : "holds the money of"
    journal_entry ||--|{ journal_line : "is made of"
    ledger_account ||--o{ journal_line : "is moved by"
    journal_entry |o--o| journal_entry : "reverses"
    accounts {
        varchar id PK
        varchar account_holder_name
        varchar account_number UK
        enum account_status
        enum account_type
        decimal balance
        datetime created_at
        decimal daily_transaction_limit
        varchar email
        varchar phone UK
        datetime updated_at
        varchar owner_id "no FK, id only"
        char currency
        bigint ledger_account_id FK, UK "nullable"
        varchar account_tier
    }
    ledger_account {
        bigint id PK
        varchar code UK "nullable"
        enum owner_type
        varchar owner_ref "nullable"
        enum type
        char currency
        decimal balance
        bigint version
        datetime created_at
    }
    journal_entry {
        bigint id PK
        varchar type
        varchar reference "nullable"
        varchar idempotency_key UK
        varchar correlation_id "nullable"
        varchar created_by "nullable"
        bigint reverses_entry_id FK, UK "nullable"
        datetime created_at
    }
    journal_line {
        bigint id PK
        bigint entry_id FK
        bigint ledger_account_id FK
        enum direction
        decimal amount
        char currency
    }
```

- `ledger_account` holds customer wallets (`owner_type = USER`) and the bank's own accounts (`owner_type = SYSTEM`), such as `TRANSFER_IN_FLIGHT:NGN` and `PAYOUT_PAYABLE:NGN`.
- One `journal_entry` has two or more `journal_line` rows, and its debits equal its credits.
- `ledger_account.balance` is a saved total, so reads are fast. A job compares it with the journal every hour.
- `accounts.balance` is an older copy for display. The ledger is the truth.

**Example: Ada sends ₦1,000 to Bola**

| Entry | Debit | Credit | Idempotency key |
|---|---|---|---|
| `TRANSFER_HOLD` | Ada ₦1,000 | `TRANSFER_IN_FLIGHT` ₦1,000 | `tx-<id>-hold` |
| `TRANSFER_SETTLE` | `TRANSFER_IN_FLIGHT` ₦1,000 | Bola ₦1,000 | `tx-<id>-final` |

A refund (`TRANSFER_RELEASE`) uses the **same** `tx-<id>-final` key. So one transfer can be settled or refunded, but never both.

## 4. account_db: reviews and approvals

```mermaid
erDiagram
    account_verification ||..o{ verification_attempt : "same owner_id"
    account_verification {
        varchar owner_id PK "no FK, id only"
        varchar identity_status
        varchar upgrade_status
        char bvn_last_four "nullable"
        varchar document_type "nullable"
        varchar address_status
        datetime identity_verified_at "nullable"
        datetime account_upgraded_at "nullable"
        datetime created_at
        datetime updated_at
        varchar review_reason "nullable"
        varchar reviewed_by "nullable"
        datetime reviewed_at "nullable"
    }
    verification_attempt {
        varchar owner_id PK "no FK, id only"
        varchar purpose PK
        datetime last_attempt_at "nullable"
    }
    account_unblock_request {
        bigint id PK
        varchar account_number "no FK, id only"
        varchar reason
        varchar requested_by
        varchar requested_by_email "nullable"
        datetime created_at
        datetime expires_at
        enum status
        varchar decided_by "nullable"
        varchar decided_by_email "nullable"
        datetime decided_at "nullable"
        varchar decision_reason "nullable"
        varchar waiting_account UK "nullable"
    }
    admin_adjustment_request {
        bigint id PK
        enum direction
        varchar account_number "no FK, id only"
        decimal amount
        char currency
        varchar reason
        varchar idempotency_key
        varchar requested_by
        datetime created_at
        datetime expires_at
        enum status
        varchar decided_by "nullable"
        datetime decided_at "nullable"
        varchar decision_reason "nullable"
        bigint entry_id "no FK, id only"
    }
    receipt_review {
        bigint id PK
        varchar source
        varchar provider_reference
        varchar deposit_id "no FK, id only"
        varchar reason
        char currency "nullable"
        decimal amount "nullable"
        json payload
        datetime received_at
        enum status
        varchar resolution "nullable"
        varchar resolved_by "nullable"
        datetime resolved_at "nullable"
    }
```

- `account_verification` is shortened here. The table also has the customer's name, address, document images, face video, scores and consent times. The images, the video and the address are encrypted, and deleted with the decision.
- `account_unblock_request.waiting_account` is a generated column with a unique key. It allows only **one waiting request** for each account.
- `admin_adjustment_request` is a request to credit or debit an account. No money moves until a second person approves it. `entry_id` is then the journal entry it made.
- `receipt_review` keeps card receipts that could not be credited safely, so that a person can look at them.

## 5. transaction_db

```mermaid
erDiagram
    transactions ||..o| transaction_risk_review : "is reviewed in"
    transactions {
        varchar id PK
        decimal amount
        datetime completed_at "nullable"
        datetime created_at
        varchar description "nullable"
        varchar failure_reason "nullable"
        varchar receiver_account_number "no FK, id only"
        varchar reference_number
        varchar sender_account_number "no FK, id only"
        enum status
        enum type
        varchar sender_user_id "no FK, id only"
        bigint version
        datetime held_at "nullable"
        varchar final_status "nullable"
        varchar final_reason "nullable"
        datetime final_claimed_at "nullable"
        datetime verification_started_at "nullable"
        int fraud_check_retries
        datetime fraud_check_retry_at "nullable"
    }
    transaction_risk_review {
        varchar transaction_id PK "no FK, id only"
        enum outcome
        varchar note
        varchar reviewed_by
        datetime reviewed_at
    }
```

- `status` is one of `PENDING`, `PROCESSING`, `PENDING_VERIFICATION`, `SETTLING`, `REFUNDING`, `COMPLETED`, `FAILED`, `FLAGGED` or `EXPIRED`.
- `final_status` and `final_claimed_at` record the decision **before** the money moves, so recovery can finish it after a crash.

## 6. wallet_db

```mermaid
erDiagram
    outbound_daily_usage ||..o{ outbound_payout : "limits, by account and day"
    pin_credential {
        varchar user_id PK "no FK, id only"
        varchar pin_hash "nullable"
        int pepper_version
        int failed_count
        int lockout_level
        datetime locked_until "nullable"
        bigint version
        datetime created_at
        datetime updated_at
    }
    deposit {
        varchar id PK
        varchar user_id "no FK, id only"
        varchar account_number "no FK, id only"
        decimal amount
        varchar currency
        varchar status
        varchar payment_intent_id "no FK, id only"
        varchar failure_reason "nullable"
        datetime expires_at
        bigint version
        datetime created_at
    }
    outbound_payout {
        bigint id PK
        varchar type
        varchar user_id "no FK, id only"
        varchar account_number "no FK, id only"
        decimal amount
        decimal fee
        varchar currency
        varchar bank_code
        varchar destination_account_number
        varchar destination_account_name "nullable"
        varchar narration "nullable"
        varchar state
        varchar failure_reason "nullable"
        tinyint release_pending
        varchar provider_reference "nullable"
        varchar active_provider "nullable"
        int retry_count
        datetime next_retry_at "nullable"
        bigint version
        datetime created_at
        datetime updated_at
        varchar idempotency_key
    }
    outbound_daily_usage {
        varchar account_number PK "no FK, id only"
        date usage_day PK
        decimal total
        bigint version
    }
    beneficiary {
        bigint id PK
        varchar user_id "with bank_code and account_number: UK"
        varchar name
        varchar bank_code
        varchar bank_name
        varchar account_number
        datetime created_at
    }
    name_enquiry {
        varchar ref PK
        varchar user_id "no FK, id only"
        varchar bank_code
        varchar account_number
        varchar account_name
        datetime expires_at
        datetime created_at
    }
```

- `pin_credential.pin_hash` is an Argon2id hash. The PIN itself is never stored.
- `outbound_payout` covers both withdrawals and transfers to other banks. The allowed states are in [ARCHITECTURE.md](../ARCHITECTURE.md#54-bank-payout-withdrawal-or-transfer-to-another-bank).
- `outbound_daily_usage` has one row for each account and day. It enforces the daily limit.

## 7. payment_db

```mermaid
erDiagram
    payout_dispatch {
        varchar payout_key PK "no FK, id only"
        varchar event_id UK
        json request_payload
        varchar active_provider
        varchar state
        int retry_count
        datetime next_retry_at "nullable"
        varchar provider_reference "nullable"
        varchar failure_reason "nullable"
        datetime created_at
        datetime updated_at
    }
    payments {
        varchar id PK
        varchar account_number "no FK, id only"
        decimal amount
        datetime created_at
        varchar currency "nullable"
        varchar description "nullable"
        varchar failure_reason "nullable"
        enum status "nullable"
        varchar stripe_charge_id "nullable"
        varchar stripe_payment_intent_id "nullable"
        datetime updated_at
    }
    paystack_recipient {
        char account_fingerprint PK
        varchar recipient_code UK
        datetime created_at
    }
```

- `payout_dispatch.payout_key` is `out-<outbound_payout.id>`. It is the primary key, so one payout is queued only once.
- `payments` belongs to an older payment-order flow. `paystack_recipient` is from a provider that is no longer used.

## 8. Support tables

These have the same job in more than one database, so they are not in the diagrams.

| Table | Databases | Job |
|---|---|---|
| `*_outbox` | account, transaction, wallet, payment | Events saved in the same database transaction as the change, then sent to Kafka |
| `*_processed_event` | account, wallet, payment | Ids of events already handled, so a repeated event changes nothing |
| `*_idempotency_record` | account, transaction, wallet | The answer to a request, so a retry gets the same answer and does not pay twice |
| `*_audit_log` | auth, account, transaction, wallet | Who did what, and when. Rows cannot be changed or deleted |

## 9. Rules kept by the database

These rules hold even if the application code has a bug.

| Rule | How |
|---|---|
| Journal rows are never changed or deleted | `BEFORE UPDATE` and `BEFORE DELETE` triggers on `journal_entry` and `journal_line` |
| Audit rows are never changed or deleted | The same triggers on every `*_audit_log` |
| A risk review is final | The same triggers on `transaction_risk_review` |
| Approval requests are never deleted, and only allowed changes pass | Guard triggers on `admin_adjustment_request`, `staff_access_request` and `account_unblock_request` |
| An approval needs two different people | `CHECK` constraint `decided_by <> requested_by` on the three request tables |
| One idempotency key makes one journal entry | Unique key on `journal_entry.idempotency_key` |
| An entry is reversed only once | Unique key on `journal_entry.reverses_entry_id` |
| One account has one wallet in the ledger | Unique key on `accounts.ledger_account_id` |
| One waiting unblock request for each account | Unique key on `account_unblock_request.waiting_account` |
