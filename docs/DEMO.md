# The public demo

A complete copy of ELI-PAY with made-up people and **no real money**. It is live at **https://elipay-demo.duckdns.org**.

## Logins

The password for every login is **`Demo-Bank-2026`**. The transfer PIN of the three customers is `1234`. Only Ada's email codes are shown, so use her for large transfers.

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

## What to try (3 minutes)

1. Sign in as **Customer** and open **Transfers**. Click **Use Bola's account number**, and send ₦700,000. This is unusual for the customer, so the app asks for an email code. The code is on the same page. The PIN is `1234`.
2. Open **Settings → Security**, and click **Freeze my account**.
3. Sign in as **Risk analyst**. Open **Accounts**, and ask to unblock the customer. The same person cannot approve it.
4. Sign in as **Compliance**. Open **Approvals**, and approve it.
5. Sign in as **Finance**. Open **Reconciliation**: the ledger still balances.

## Start it

You need Docker with Compose 2.24 or newer, and about 5 GB of free memory. The first start builds everything and takes a while.

```bash
cd bankend
./scripts/demo.sh up
```

Open http://localhost:8088. The demo has its own containers, ports and database, so it does not touch your development data.

| Command | What it does |
|---|---|
| `./scripts/demo.sh up` | Start it |
| `./scripts/demo.sh status` | What is running |
| `./scripts/demo.sh reset` | Delete all demo data and start fresh |
| `./scripts/demo.sh stop` | Stop it and keep its data |

## In the browser, with GitHub Codespaces

[![Open in GitHub Codespaces](https://github.com/codespaces/badge.svg)](https://codespaces.new/elijah571/digital-banking-system)

Choose a **4-core** machine. It uses the free hours of your own GitHub account. When it is ready, open port **8088** from the **Ports** tab. To let someone else open it, set the visibility of that port to **Public**. Stop the codespace afterwards.

## On a server

You need a Linux server with 8 GB of memory and 30 GB of disk, and a domain that points to its IP address. Open only ports 80 and 443 to everybody, and port 22 to yourself.

```bash
git clone https://github.com/elijah571/digital-banking-system.git
cd digital-banking-system/bankend
./scripts/demo.sh up bank.example.com
```

The certificate for HTTPS is made by itself.

### New code goes live by itself

```bash
./scripts/demo.sh auto on
```

Every 5 minutes the server looks at the `main` branch on GitHub. When there is new code **and all GitHub tests passed**, it saves a backup, builds the code and starts it. `./scripts/demo.sh update` does the same now, and `auto off` stops it. What happened is in `~/demo-update.log`.

The server asks GitHub, not the other way round. So GitHub has no key of the server, and port 22 stays closed for the world. Whoever can merge into `main` can change the live site, so protect that branch.

### SSH from any place (AWS)

The security group rule for SSH allows one home address, and that address changes when your internet restarts. The website is not affected. To stop editing the rule, set its source to the prefix list `com.amazonaws.<region>.ec2-instance-connect`. Then open the terminal in the browser: EC2 > Instances > Connect > EC2 Instance Connect, with the user `ubuntu`.

### The people who sign up stay

`up` and `stop` keep all data. Only `reset` deletes it, and it asks you to type `DELETE` first. `auto on` also saves a copy every night. Without it, add this line yourself (`crontab -e`):

```cron
0 3 * * * cd $HOME/digital-banking-system/bankend && ./scripts/demo.sh backup >> $HOME/demo-backup.log 2>&1
```

The last 14 copies are in `~/elipay-backups`. To put one back, run `./scripts/demo.sh restore ~/elipay-backups/<file>`. They are on the same server, so download one sometimes, together with `demo.env`. Both are private.

## How it stays safe

- **One public door.** Caddy serves the website and passes `/api` to the gateway. Databases, Kafka and the services have no open port.
- **Nobody can lock others out.** The shared logins can't change their password or PIN. There is no password reset for them, because everybody can read the emails of Ada. They can't send identity papers either.
- **Visitors can create their own account.** They use a real email and confirm it with a 6-digit code. A code lasts 10 minutes and has 5 tries; a new one can be asked for after 30 seconds, at most 5 times an hour. Anybody can sign in as demo staff, so the gateway hides the emails of visitors from every shared login (`p***@gmail.com`). They can reset their password by email.
- **Demo staff cannot touch real people.** Anybody can sign in as demo staff, so the gateway lets those logins block, review and approve only for Ada, Bola and Chidi. They can look at the accounts of people who signed up, without the full email or phone number. The private super admins do the real work: they approve payouts from ₦100,000 and open blocked accounts.
- **Identity papers are protected.** A visitor with their own account can send a picture and a face video. They are encrypted in the database (AES-256-GCM, `KYC_ENCRYPTION_KEY` in `demo.env`), and deleted with the decision. Of the BVN, only the last 4 digits are saved. The shared staff logins see only made-up applicants. Only the super admins, and staff they appoint with their own email, open the papers of real people, and each opening is in the audit log. The page tells visitors that a sample picture is enough.
- **Support tickets are private too.** The shared support login sees and answers only the tickets of made-up customers, so a stranger cannot read what a real person writes, or answer in the name of the bank.
- **Nobody is flooded with emails.** One address gets at most 30 emails an hour, and the demo sends at most 400 a day. The emails of the demo logins are never sent; the page shows those of Ada. The services refuse to start with this inbox in production.
- **The super admins are private.** Their passwords are random and are only in `demo.env` on the server.
- **It repairs itself.** `demo-keeper` checks every 5 minutes. It adds demo money, opens the blocked accounts of the demo logins after 20 minutes, and keeps a payout, a risk alert, a support ticket and sample identity papers for staff to work on.
- **No live keys.** The script refuses a live Stripe key, and any Monnify address that is not the sandbox.
- **Names of account owners.** A signed-in customer sees the whole name before sending money, as in every bank app, at most 20 checks in 10 minutes. The Monnify sandbox can answer with the names of real people. So the shared staff logins see only a part in the payout queue (`ELIJAH P***`), and what is saved in the shared customer logins is removed after an hour. The staff search of a shared login does not look in emails or phone numbers.

## Emails: let people create an account

Without a mailbox the demo works, but nobody can create an account. To turn it on, use a Gmail address made for this project:

1. Turn on 2-Step Verification in the Google account, then make an **app password** at https://myaccount.google.com/apppasswords.
2. Put both in `bankend/demo.env`: `SMTP_MAIL=<the address>` and `SMTP_PASSWORD=<the app password>`. Also `OPS_ALERT_EMAIL=<your own email>`, to get an email when a real person opens a ticket or sends identity papers.
3. Run `./scripts/demo.sh up` again. It says `emails: sent from <the address>`.

## Optional: card payments

Put your Stripe **test** keys in `bankend/demo.env`. In the Stripe dashboard (test mode), add a webhook for `https://<your domain>/api/v1/payments/webhook` with the events `payment_intent.succeeded`, `payment_intent.payment_failed`, `charge.dispute.funds_withdrawn`, `charge.dispute.funds_reinstated`, `refund.created`, `refund.updated` and `refund.failed`, and put its secret in `STRIPE_WEBHOOK_SECRET`. Then run `./scripts/demo.sh up` again, and pay with card `4242 4242 4242 4242`. To see a chargeback, pay with Stripe's test card `4000 0000 0000 0259`: the payment works, and then the card's bank takes it back.

## Optional: bank transfers with the Monnify sandbox

Without keys, bank transfers go to two simulated banks. With the keys of a Monnify **sandbox** account, the bank list also has the real bank names, and those transfers go through the sandbox. No real money moves.

1. Ask integration-support@monnify.com to turn off the OTP for API payouts on the sandbox account. With the OTP on, every transfer waits for a code.
2. Put `MONNIFY_API_KEY`, `MONNIFY_SECRET_KEY` and `MONNIFY_SOURCE_ACCOUNT_NUMBER` in `bankend/demo.env`.
3. Run `./scripts/demo.sh up` again. It says `bank transfers: simulated banks and the Monnify sandbox`.
