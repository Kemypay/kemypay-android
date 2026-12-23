# Acme Shop — the KemyPay Android example

A one-product shop that takes payment in **crypto (from anywhere)** and **mobile money**, in test mode:

| Folder | What it is |
|---|---|
| [`server`](server) | The merchant server, in Kotlin (JDK HTTP server). Creates payment sessions with the **secret** key, gives the app only the `client_secret`, verifies webhooks and ships each order once. |
| [`android-app`](android-app) | The Jetpack Compose app. Uses only the **publishable** key: product → checkout (crypto first, then mobile money) → crypto payment with QR code / mobile money approval → paid. Also opens the KemyPay hosted page in a Custom Tab. |

## 1. Run the server

You need a JDK 17 and your **test** keys (Developers → API keys, Developers → Webhooks).

```bash
export KEMYPAY_SECRET_KEY=sk_test_fake_…      # server side only, never in the app
export KEMYPAY_WEBHOOK_SECRET=whsec_fake_…    # signing secret of your webhook endpoint
./gradlew :examples:server:run                # http://localhost:3000
```

| Route | What it does |
|---|---|
| `POST /api/checkout` `{"currency":"USD"}` | Creates the session (price set on the server: 9.00 USD, 8.50 EUR or 5000 XAF) and returns `order`, `client_secret`, `url`, `expires_at`. |
| `GET /api/orders/{order}` | Order status, confirmed by the webhook (or by reading the session with the secret key). |
| `POST /webhooks/kemypay` | Verifies `X-KemyPay-Signature` on the raw body, ignores duplicate deliveries, ships once. |

To receive webhooks on your machine, expose port 3000 with a tunnel of your choice and register
`https://<your-tunnel>/webhooks/kemypay` as a test webhook endpoint (events `payment_session.*`). Without a tunnel the
order is still confirmed by `GET /api/orders/{order}`, which reads the session with the secret key.

## 2. Run the app

Open the repository in Android Studio (it needs the Android SDK), then put your test publishable key in
`~/.gradle/gradle.properties` (never in Git):

```properties
KEMYPAY_PUBLISHABLE_KEY=pk_test_fake_…
ACME_SERVER_URL=http://10.0.2.2:3000
```

`10.0.2.2` is your machine as seen from the Android emulator (on a device, use your machine's address on the local
network). Run the `examples.android-app` configuration.

## 3. Pay in test mode

- **Crypto**: choose USDT on Tron (or any other crypto shown), send the exact amount from a test-network wallet with free
  test coins. The status goes "Waiting for your transfer" → "Transfer seen, confirming…" → paid.
- **Mobile money**: choose a currency that offers it, then a number whose **last 3 digits** choose the outcome:
  `…789` paid, `…129` paid after about 60 s, `…049` insufficient balance, `…039` not approved (Cameroon: `670000789`).

## Where to look

| File | What it shows |
|---|---|
| [`android-app/…/CheckoutViewModel.kt`](android-app/src/main/kotlin/com/example/acmeshop/CheckoutViewModel.kt) | The SDK client (`KemyPayAndroid.create`), every call in `viewModelScope`, `pollSession` collected as a Flow, errors by class and code |
| [`android-app/…/ui/CheckoutScreen.kt`](android-app/src/main/kotlin/com/example/acmeshop/ui/CheckoutScreen.kt) | Crypto tab first (every network and crypto of the session), then mobile money (country, operator, number) |
| [`android-app/…/ui/CryptoPaymentScreen.kt`](android-app/src/main/kotlin/com/example/acmeshop/ui/CryptoPaymentScreen.kt) | Exact amount, QR code, address, memo, countdown, live status, "Open in my wallet" |
| [`android-app/…/MainActivity.kt`](android-app/src/main/kotlin/com/example/acmeshop/MainActivity.kt) | `KemyPayCustomTabs.launcher(this)` for the hosted page |
| [`server/…/Shop.kt`](server/src/main/kotlin/com/example/acme/Shop.kt) | Price on the server, idempotent `reference`, fulfil once |
| [`server/…/Webhook.kt`](server/src/main/kotlin/com/example/acme/Webhook.kt) | Webhook signature check (HMAC-SHA256, constant time, 5-minute tolerance) |
