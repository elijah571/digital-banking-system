# Test every endpoint in Postman

115 requests with data, in order. Email links and codes are filled in by themselves, so you can run all of it with one click.

## 1. Get your computer ready

The backend must be running, and `.env` must have two super admins.

```bash
cd bankend
./scripts/postman.sh start
```

This makes bank payouts use the simulator, and keeps the emails of the made-up customers for Postman. It does not change `.env`.

## 2. Import two files

In Postman, click **Import** and choose:

1. `postman/digital-banking.postman_collection.json`
2. `postman/local.postman_environment.json`

Then choose the environment **ELI-PAY local** at the top right.

> The environment file holds your admin passwords. Git ignores it. Never commit it or share it. If you are signed in to Postman, it can also copy the values to your Postman account.

## 3. Run

**Everything:** click the three dots next to the collection, then **Run**. Set **Delay** to `300` ms and click **Run**. It takes about 4 minutes.

**One by one:** send **0. Start here** first, then go down the list. Later requests use the answers of earlier ones, so do not skip. A login lasts 15 minutes. After that, send the "Log in" requests again.

You can run it as often as you like. Each run makes new customers.

## 4. Go back to your own settings

```bash
./scripts/postman.sh stop
```

## Good to know

- **A red code can be the right answer.** For example, "Wrong PIN is refused" expects 403. Look at the **Test Results** tab: it says PASSED or FAILED.
- **Card deposits** need Stripe **test** keys in `.env`. Without them the answer is 503, and the tests accept it.
- **Internal endpoints** (`/internal/v1/...`) are not here. Only the services may call them, with their own signed tokens. The last request checks that the gateway refuses them.

| Problem | What to do |
|---|---|
| "The email arrived" fails | Run `./scripts/postman.sh start` again |
| "Payouts use the simulator" fails | Run `./scripts/postman.sh start` again |
| 401 Unauthorized | The login is over. Send the "Log in" request again |
| 429 Too Many Requests | Wait a few seconds, and set the delay to 300 ms or more |
| `{{adaAccount}}` in the address | You skipped a request. Start again from folder 0 |
