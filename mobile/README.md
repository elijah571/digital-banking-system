# Eli-Pay mobile app

The customer side of the bank, for Android and iPhone. It is built with React Native and Expo SDK 58, uses the same API as the
[website](../frontend), and has the same colours, words and steps.

Customers can sign in, see balances and history, send money to another customer or another bank, confirm an unusual transfer
with an email code, withdraw, add money by card, save beneficiaries, change their PIN or password, and freeze their account.

## Install it on Android

Download the [APK](https://github.com/elijah571/digital-banking-system/releases/latest/download/elipay.apk) and open it on the phone. It uses the public demo, so there is nothing to set up.

To build a new one: `npx eas-cli build --platform android --profile apk`. Then add the file to a GitHub release with the name `elipay.apk`.

## Run the code on your phone

You need Node.js 22.13 or newer, and an Android phone with the **Expo Go** app from the Play Store. If Expo Go says that this project
needs another version, install the one for SDK 58 from [expo.dev/go](https://expo.dev/go).

On an iPhone, Expo Go needs an Apple Developer account. See [Expo's guide](https://docs.expo.dev/get-started/expo-go/).

```bash
cd mobile
npm install
npx expo start
```

Scan the QR code with Expo Go. The phone and the computer must use the same Wi-Fi. If they
cannot find each other, use `npx expo start --tunnel`.

The app talks to the [public demo](../README.md#live-demo) by default. Sign in with `ada@demo.elipay.example`, password
`Demo-Bank-2026`, transfer PIN `1234`.

## Settings

Copy `.env.example` to `.env` to change them, then start again with `npx expo start --clear`.

| Name | What it does |
|---|---|
| `EXPO_PUBLIC_API_URL` | The bank to use. For a bank on your computer, use the computer's network address, such as `http://192.168.1.20:18080` |
| `EXPO_PUBLIC_DEMO` | `true` for the shared demo: the emails of the shared customer appear in the app. `false` turns on "Forgot password?" |
| `EXPO_PUBLIC_WEBSITE_URL` | The website of your own bank, for the steps that are finished there |
| `EXPO_PUBLIC_STRIPE_PUBLISHABLE_KEY` | Leave it empty for the demo: the app asks the demo server. For your own bank, a Stripe **test** key (`pk_test_…`); without it, deposits are off |

These values are built into the app, so anybody can read them. Never put a secret key here.

## How it is made

| Folder | What is inside |
|---|---|
| `src/app` | One file for each screen (Expo Router) |
| `src/ui` | The shared look: buttons, forms, menu, dialogs |
| `src/store` | The API calls (RTK Query) and the payment that is being filled in |
| `src/session.js` | Signing in, renewing the login and signing out |
| `src/utils` | Money, dates, history, PDF and CSV files, lists with search and pages, account checks and safe payment retries |

- **The login is safe on the phone.** The refresh token is in the Keychain or Keystore. The access token is only in memory. The
  password and the PIN are never saved.
- **A lost connection or a restart never sends money twice.** The `Idempotency-Key` is saved in the secure storage before the
  request leaves. If there is no answer, the app asks the bank what happened to that key, also after it was closed and opened
  again. The send button comes back only after a clear answer. A payment that cannot be saved is not sent.
- **Amounts are compared in kobo**, not with decimal numbers. The backend always decides.

## Not in the app

- Staff tools. Staff who sign in are sent to the website.
- Sending identity papers. The app shows the status, and opens the website for the picture and the face video.

## Tests

```bash
npm test
```
