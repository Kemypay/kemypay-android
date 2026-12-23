# KemyPay for Android

**Get paid in crypto by customers anywhere in the world, and by mobile money where that is how they pay — from your
Android app. Your secret key never leaves your server.**

<p align="center"><img src="docs/screenshots/flow.png" alt="How a payment flows with the KemyPay Android SDK: create the session on your server, show it in the app, pay with crypto or mobile money, confirm with a signed webhook" width="900"></p>

`com.kemypay:kemypay-android` is the official Android SDK of [KemyPay](https://kemypay.com), the native counterpart of
[kemypay.js](https://docs.kemypay.com/guides/kemypay-js). Your server creates a payment session; your app lets the
customer pay it, with your own Jetpack Compose (or View) screens or the KemyPay hosted page in a Custom Tab.

- **Kotlin first**: `suspend` functions, a `Flow` to follow the payment, coroutine cancellation everywhere.
- **Typed and immutable**: every API field is a Kotlin property; amounts are `String`, never `Double`.
- **Safe by design**: publishable keys only (a secret key is refused at once), the amount is fixed by your server,
  only KemyPay pages of the session are ever opened.
- **Light**: two JetBrains libraries (`kotlinx-coroutines`, `kotlinx-serialization-json`) and AndroidX Browser for
  Custom Tabs. No OkHttp, no Retrofit, no reflection: the default transport is `HttpURLConnection`, and you can plug
  your own client.
- **Test mode** built in: `pk_test_` keys, no real money.

> **Full documentation:** [docs.kemypay.com](https://docs.kemypay.com), starting with
> [Payment sessions](https://docs.kemypay.com/guides/payment-sessions).

---

## Contents

- [What you can collect](#what-you-can-collect)
- [Install](#install)
- [Quick start](#quick-start)
- [The example app](#the-example-app)
- [Step by step](#step-by-step)
- [The hosted payment page](#the-hosted-payment-page)
- [Following a payment](#following-a-payment)
- [Webhooks (your server)](#webhooks-your-server)
- [Errors](#errors)
- [Test mode](#test-mode)
- [Going live](#going-live)
- [API reference](#api-reference)
- [Security](#security)
- [Modules and building from source](#modules-and-building-from-source)
- [Links and support](#links-and-support)

---

## What you can collect

You price in your own currency (**USD** or **EUR**, or a local currency), you choose the methods on your server (both
by default), your customers pay in their language (38 languages), and your server gets a signed webhook when the
money is in.

### Crypto, worldwide

Customers pay from any wallet or exchange, wherever they are.

- **Stablecoins** (USDT, USDC) and **major coins** (BTC, ETH, SOL, TRX, TON, BNB, POL, LTC, DOGE).
- On the networks your customers already use: **Bitcoin, Tron, Ethereum, Base, Solana, Polygon, BNB Chain, Arbitrum,
  Optimism, TON, Litecoin, Dogecoin**.
- You get the exact amount (network fee included), the address, the memo when a network needs one, a wallet link and a
  QR code. The customer can switch crypto until money arrives.

The networks and cryptos open for a session come from `getCryptoOptions(clientSecret)`: show that list, never a list
written in your app.

### Mobile money

In the countries where people pay from their phone, the customer enters their number and approves the payment on their
phone with their PIN. **12 countries, 24 operators**:

| Country | Operators |
|---|---|
| Benin | MTN, Moov |
| Cameroon | MTN, Orange |
| Congo-Brazzaville | MTN, Airtel |
| Côte d'Ivoire | MTN, Orange |
| DR Congo | Vodacom M-Pesa, Airtel, Orange |
| Gabon | Airtel, Moov |
| Kenya | M-Pesa |
| Rwanda | MTN, Airtel |
| Senegal | Orange, Free |
| Sierra Leone | Orange |
| Uganda | MTN, Airtel |
| Zambia | MTN, Airtel, Zamtel |

Operators open, close and change their limits: the live list of a session is in `session.mobileMoneyCountries` (with the
operator codes and what the customer pays), and the full list in `GET /v1/mobile-money/countries`.

### Choosing the methods

| Your server sends | The session offers |
|---|---|
| nothing | **crypto and mobile money** |
| `"methods": ["crypto"]` | crypto only |
| `"methods": ["mobile_money"]` | mobile money only |

The app only sees what you allowed (`session.methods`), and the API refuses any other method.

## Install

```kotlin
dependencies { implementation("com.kemypay:kemypay-android:0.1.0") }
```

Requires `minSdk` 26 (or core library desugaring for older devices), Kotlin 2.0+ and the `INTERNET` permission (merged
from the SDK's manifest). Pure Kotlin/JVM code (a desktop app, a test) can use `com.kemypay:kemypay-android-core`
alone.

## Quick start

Your server created a session and gave the app its `client_secret` ([step 1](#1-create-a-session-on-your-server)). In
your `ViewModel`:

```kotlin
val kemypay = KemyPayAndroid.create(application, "pk_test_fake_…") // app language + Custom Tabs

viewModelScope.launch {
    // Crypto, from anywhere: the exact amount and the address
    val payment = kemypay.payWithCrypto(clientSecret, CryptoPaymentParams(currency = "USDT", network = "TRON"))
    show("Send ${payment.amount} ${payment.currency} to ${payment.address}")

    val session = kemypay.awaitSession(clientSecret) // returns when paid, expired or cancelled
    if (session.isPaid) showThanks() // your server ships on the signed webhook
}
```

Mobile money is one call too:

```kotlin
kemypay.payWithMobileMoney(clientSecret, MobileMoneyPaymentParams(country = "CMR", operator = "MTN_CMR", phone = "670000789"))
// the customer approves on their phone; follow it with pollSession
```

## The example app

The [examples](examples) folder is a complete one-product shop, **Acme Shop**: a Jetpack Compose app
([examples/android-app](examples/android-app)) and its Kotlin merchant server ([examples/server](examples/server)).
Crypto first, then mobile money, live status, verified webhooks. Run it in test mode in a few minutes
([instructions](examples/README.md)).

> **About the pictures in this README.** The SDK is built and tested here on a plain JVM, without an Android device, so
> this README shows no phone screenshot of the example app. The pictures are the **payment flow** (above) and the
> **KemyPay hosted page** (below), which is exactly what `openHostedPage` opens in a Custom Tab. The example app's
> own screens are in the sources, with Compose previews you can open in Android Studio.

| Screen of the example app | SDK calls |
|---|---|
| **Product** (`ShopScreen.kt`): price shown for information, USD by default | your server: `POST /api/checkout` |
| **Checkout** (`CheckoutScreen.kt`): crypto tab first, then mobile money | `retrieveSession`, `getCryptoOptions` |
| **Crypto payment** (`CryptoPaymentScreen.kt`): exact amount, QR code, address, memo, countdown, live status | `payWithCrypto`, `pollSession` |
| **Mobile money** (`CheckoutScreen.kt`): country, operator, number, "approve on your phone" | `payWithMobileMoney`, `pollSession` |
| **Paid** (`PaidScreen.kt`): order confirmed by your server (webhook) | `pollSession` → your server |
| "Pay on the secure KemyPay page instead" | `openHostedPage` + `KemyPayCustomTabs` |

## Step by step

### 1. Create a session on your server

```bash
curl https://api.kemypay.com/v1/payment-sessions \
  -H "Authorization: Bearer sk_test_fake_…" \
  -H "Content-Type: application/json" \
  -d '{ "amount": "9.00", "currency": "USD", "description": "Premium T-shirt", "reference": "order-1042" }'
```

The answer contains `id`, `client_secret`, `url`, `methods` and `expires_at` (15 minutes). Give **only** the
`client_secret` (and, if you want, the `url`) to the app. `amount` is a **string** and comes from **your database**,
never from the app. `reference` makes the call idempotent: a retry with the same body returns the same session.
A ready-to-run Kotlin server is in [examples/server](examples/server).

### 2. Read the session in the app

```kotlin
val kemypay = KemyPayAndroid.create(context, "pk_test_fake_…")

val session = kemypay.retrieveSession(clientSecret)
println("${session.amount} ${session.currency}") // "9.00 USD", a String
println(session.methods)                          // [CRYPTO, MOBILE_MONEY]
```

### 3a. Crypto (worldwide)

```kotlin
val options = kemypay.getCryptoOptions(clientSecret)
for (network in options.networks) {
    for (crypto in network.cryptos) println("${crypto.currency} on ${network.name}, network fee ${crypto.networkFee}")
}
// options.payment: the crypto payment already opened (screen reopened), or null

val payment = kemypay.payWithCrypto(clientSecret, CryptoPaymentParams(currency = "USDT", network = "TRON"))
showAmount("${payment.amount} ${payment.currency}") // exact amount, network fee included
showAddress(payment.address)
payment.memo?.let { showMemo(it) }                   // REQUIRED on some networks (TON): always show it
payment.payUri?.let { showWalletButton(it) }         // ACTION_VIEW opens the customer's wallet, pre-filled
// Draw the QR code from payUri ?: address (see examples/android-app QrCode.kt); payment.qr is also an SVG data URI.
```

The customer has 30 minutes to send. Paying from an exchange? Tell them the amount **received** must be exact
(exchanges often deduct their fee). The crypto can be changed until money arrives.

### 3b. Mobile money

```kotlin
val country = session.mobileMoneyCountries!!.first() // code "CMR", name "Cameroon", dialCode "237"
val operator = country.operators.first()             // code "MTN_CMR", total = what the customer pays

kemypay.payWithMobileMoney(clientSecret, MobileMoneyPaymentParams(country.code, operator.code, "670000789"))
// The customer approves on their phone: follow the session.
```

### 4. Follow the payment, then trust your server

```kotlin
viewModelScope.launch {
    kemypay.pollSession(clientSecret).collect { s ->
        when {
            s.isPaid -> showThanks()
            s.payment.status == PaymentAttemptStatus.FAILED -> showRetry(s.payment.failureReason) // session stays open
            s.payment.crypto?.status == CryptoPaymentStatus.SEEN -> showConfirming()
            s.payment.crypto?.status == CryptoPaymentStatus.WRONG_AMOUNT_WAITING -> showSendTheRest()
        }
    }
}
```

The app may show "paid", but **ship only when your server says so**: on the signed `payment_session.completed`
webhook, or after `GET /v1/payment-sessions/{id}` with your secret key.

## The hosted payment page

No time to build a payment screen? Open the KemyPay hosted page of the session in a **Custom Tab**: mobile-first, every
method you allowed, 38 languages, the customer's own browser (saved passwords, wallets).

<p align="center"><img src="docs/screenshots/hosted-page-choice.png" alt="Hosted payment page: choose crypto or mobile money" width="720"></p>
<p align="center"><img src="docs/screenshots/hosted-page-crypto.png" alt="Hosted payment page: USDT on Tron, QR code and countdown" width="720"></p>
<p align="center"><img src="docs/screenshots/hosted-page-mobile-money.png" alt="Hosted payment page: mobile money" width="720"></p>
<p align="center"><sub>The KemyPay hosted page, as opened by <code>openHostedPage</code>: the customer chooses crypto or mobile money, then pays (here USDT on Tron).</sub></p>

```kotlin
// In your Activity: the activity is held weakly, never leaked by a client kept in a ViewModel.
val customTabs = KemyPayCustomTabs.launcher(this, toolbarColor = 0xFFFFFFFF.toInt())

viewModelScope.launch {
    kemypay.openHostedPage(clientSecret = clientSecret, launcher = customTabs) // or url = the session url
    kemypay.pollSession(clientSecret).collect { render(it) } // keeps running while the tab is open
}
```

The SDK opens **only** a KemyPay page of this session (`https://kemypay.com/pay/session/<id>?t=…`); any other URL is
refused with `INVALID_ARGUMENT`, so a tampered response can never send your customer elsewhere. Prefer a WebView?
`hostedPageUrl(...)` returns the same checked URL without opening it. When the customer closes the tab your activity
resumes; the `pollSession` collector in `viewModelScope` already knows whether the session is paid.

## Following a payment

`pollSession` is a cold `Flow` that reads the session every 4 seconds (minimum 2), emits every new state, and completes
when the session is paid, expired or cancelled — or, with `stopOnFailure = true` (default), when a mobile money attempt
fails. Network errors, 5xx and rate limits do not stop it (it waits `retry_after`); anything else (wrong key, invalid
`client_secret`) is thrown by `collect`. It gives up after `timeout` (default 1 hour) with `TIMEOUT`, and stops at once
when the collecting coroutine is cancelled (leaving the screen). `awaitSession(...)` returns the last state only.

| Session | `payment.status` | What to show |
|---|---|---|
| `OPEN` | `NONE` | The payment choices |
| `OPEN` | `PENDING` | Crypto: address and amount (`payment.crypto.status` goes `CREATED` → `SEEN` → `PAID`). Mobile money: "approve on your phone" |
| `OPEN` | `FAILED` | `payment.failureReason`, and let the customer retry |
| `COMPLETED` | `COMPLETED` | Thank you |
| `EXPIRED` / `CANCELLED` | — | Start again (your server creates a new session) |

## Webhooks (your server)

Webhooks are verified **on your server only**: the `whsec_…` secret must never be in an app. Every delivery carries
`X-KemyPay-Signature: t=<timestamp>,v1=<hex>`, where `v1 = HMAC-SHA256("<timestamp>.<raw body>", your whsec_…)`.
Check it on the **raw** body, in constant time, refuse deliveries more than 5 minutes old or ahead, and handle each
event `id` once. A complete Kotlin implementation (JDK only, no dependency) is in
[examples/server/…/Webhook.kt](examples/server/src/main/kotlin/com/example/acme/Webhook.kt):

```kotlin
val event = try {
    KemyPayWebhook.verify(rawBody, request.header("X-KemyPay-Signature"), webhookSecret)
} catch (e: WebhookSignatureException) {
    return respond(400) // forged, altered, or older than 5 minutes
}
if (processedEvents.add(event.id) && event.type == "payment_session.completed") fulfil(event.data["reference"])
```

Events: `payment_session.completed`, `payment_session.payment_failed`, `payment_session.expired`,
`payment_session.cancelled`. Other stacks: [Webhooks](https://docs.kemypay.com/guides/webhooks).

## Errors

Every failure is a `KemyPayException`, or one of its subclasses:

```kotlin
try {
    kemypay.payWithMobileMoney(clientSecret, params)
} catch (e: PaymentSessionClosedException) {
    startAgain() // e.details?.get("status") / e.details?.get("reason") say why
} catch (e: InvalidRequestException) {
    showFieldErrors(e.fieldErrors) // {phone_number=Not a valid number for Cameroon.}
} catch (e: ApiConnectionException) {
    showOffline() // NETWORK_ERROR or TIMEOUT
} catch (e: KemyPayException) {
    showError("Something went wrong. Reference: ${e.requestId}")
}
```

| Class | When |
|---|---|
| `AuthenticationException` | `sk_…` key in the app, unknown key format, invalid or unknown `client_secret` (HTTP 401 or before any call) |
| `PermissionException` | Account restricted, live crypto not enabled, no allowed domain (HTTP 403) |
| `InvalidRequestException` | Invalid parameters (`fieldErrors`), wrong state (HTTP 400, 404, 409, 422), `INVALID_ARGUMENT` |
| `PaymentSessionClosedException` | The session can no longer be paid this way (an `InvalidRequestException`) |
| `RateLimitException` | Too many calls; wait `retryAfter` seconds (`pollSession` does it for you) |
| `ApiConnectionException` | No answer: offline, DNS, TLS, timeout |
| `ApiException` | Error on our side (5xx) or an answer that is not the KemyPay JSON (`API_ERROR`) |
| `LaunchFailedException` | Your launcher could not open the hosted page (no browser) |

| Property | Description |
|---|---|
| `code` | Stable code (constants in `KemyPayErrorCode`). Branch on it or on the class, never on `message`. |
| `message` | English explanation, for you (not for the customer). |
| `status` | HTTP status, or `0` when the error happened before or without an answer. |
| `requestId` | Same as the `X-Request-ID` of the answer. Quote it to support. |
| `details` | Extra data: invalid fields, `retry_after`, `reason`, `status`… |
| `fieldErrors` / `retryAfter` / `isTemporary` | Shortcuts for validation errors, rate limits and temporary problems. |

| HTTP | Code | What to do |
|---|---|---|
| 0 | `SECRET_KEY_IN_BROWSER` | Use your `pk_…` key. Revoke the secret key if it was ever shipped. |
| 0 | `INVALID_PUBLISHABLE_KEY` | Copy the key from Developers → API keys. |
| 0 / 401 | `INVALID_CLIENT_SECRET` | Pass the `client_secret` from your server, unchanged; or create a new session. |
| 0 | `INVALID_ARGUMENT` | Fix the call (the message says which parameter, or the URL is not a KemyPay page of the session). |
| 0 | `NETWORK_ERROR` / `TIMEOUT` | Retry. |
| 0 | `LAUNCH_FAILED` | No browser could open the page. |
| 401 | `AUTHENTICATION_REQUIRED` / `AUTHENTICATION_FAILED` / `PUBLISHABLE_KEY_REQUIRED` | Check the key and its mode. |
| 403 | `NO_ALLOWED_DOMAIN` | Add your website domain in Developers → API keys. |
| 403 | `ACCOUNT_RESTRICTED` | Contact hi@kemypay.com. |
| 403 | `CRYPTO_NOT_ENABLED` | Live crypto is opened on request; test mode works meanwhile. |
| 409 | `PAYMENT_SESSION_CLOSED` | Create a new session, or choose another crypto (`details.reason`). |
| 409 | `LIVE_CRYPTO_PRODUCTION_ONLY` | Use `https://api.kemypay.com/v1`. |
| 409 / 422 | `VALIDATION_ERROR` | Show `fieldErrors`; 409 with `details.status = "in_progress"`: a request already waits on the phone. |
| 422 | `CRYPTO_PAYMENT_FAILED` | Retry. |
| 429 | `RATE_LIMIT_EXCEEDED` | Wait `retryAfter` seconds. |
| 500 | `INTERNAL_ERROR` | Retry; contact support with `requestId`. |

Cancelling a coroutine is not an SDK error: you get the usual `CancellationException`. Keys and `client_secret`
values never appear in an exception, a message or a `toString()`.

## Test mode

Use `pk_test_` / `sk_test_` keys: sessions, payments and webhooks behave like live, without real money.

- **Crypto** runs on public **test networks** with free test coins: real delays, real events.
- **Mobile money** is simulated: the **last 3 digits** of the phone number choose the outcome — `…789` paid, `…129`
  paid after about 60 s, `…049` insufficient balance, `…039` not approved, `…029` unknown number, `…019` limit
  reached, `…069` unknown error. The number must be valid for the country (Cameroon: `670000789`).
- **Webhooks without paying**: `POST /v1/webhooks/{code}/test-event` with `{"event": "payment_session.completed"}`.

Scenarios to run before going live: [Test your integration](https://docs.kemypay.com/guides/checkout/testing).

## Going live

1. Your business is verified by our team; live crypto is opened on request ([hi@kemypay.com](mailto:hi@kemypay.com)).
2. Live keys: `sk_live_…` on your server, `pk_live_…` in your app (for example from `BuildConfig`).
3. A live webhook endpoint (`payment_session.*`) and its `whsec_…` on your server.
4. A live publishable key with **no** allowed domain at all is refused: add your website domain in
   Developers → API keys.

Full checklist: [Go live](https://docs.kemypay.com/guides/checkout/go-live).

## API reference

### `KemyPay(publishableKey, options)` / `KemyPayAndroid.create(context, publishableKey, options)`

Throws `AuthenticationException` at once if the key is not a publishable key (`SECRET_KEY_IN_BROWSER` for any `sk_…`).
Properties: `mode` (`TEST` / `LIVE`), `apiBase`, `locale`. One instance can be shared by the whole app.

| `KemyPayOptions` | Default | Description |
|---|---|---|
| `locale` | English (`KemyPayAndroid`: the app language) | One of the 38 `KEMYPAY_LOCALES` (`pt-BR` is read as `pt`). |
| `apiBase` | `https://api.kemypay.com/v1` | `https://` only (`http://localhost`, `127.0.0.1`, `10.0.2.2` accepted for local tests). |
| `timeout` | 30 s | Timeout of one HTTP attempt. |
| `maxRetries` | 2 | Retries of reads (GET) on network errors, timeouts, 5xx and short rate limits. Payments are never retried. |
| `maxRetryDelay` | 8 s | Longest wait between retries (500 ms, doubled each time). A longer `retry_after` is not retried. |
| `urlLauncher` | none (`KemyPayAndroid`: Custom Tabs) | Opens the hosted page. |
| `checkoutOrigins` | `["https://kemypay.com"]` | Origins allowed for the hosted page. Keep the default. |
| `httpClient` | `HttpUrlConnectionClient` | Your own `KemyPayHttpClient` (OkHttp, pinning, proxy, tests). |

| Method | Returns | What it does |
|---|---|---|
| `suspend retrieveSession(clientSecret)` | `PaymentSession` | Amount, currency, merchant, `methods`, `payment`, `mobileMoneyCountries`, hosted page `url`. Retried on temporary errors. |
| `suspend getCryptoOptions(clientSecret)` | `CryptoOptions` | `amountUsd`, `networks` (each with its `cryptos` and `networkFee`), `payment` already opened. |
| `suspend payWithCrypto(clientSecret, CryptoPaymentParams)` | `CryptoPayment` | Opens (or returns, for the same choice) the crypto payment: `address`, `amount`, `memo`, `payUri`, `qr`, `expiresAt`, `status`. |
| `suspend payWithMobileMoney(clientSecret, MobileMoneyPaymentParams)` | `PaymentState` | Sends the request to the phone. **Never retried automatically** (it would ring the phone twice). |
| `pollSession(clientSecret, interval, timeout, stopOnFailure)` | `Flow<PaymentSession>` | See [Following a payment](#following-a-payment). |
| `suspend awaitSession(…)` | `PaymentSession` | The last state of `pollSession`. |
| `suspend hostedPageUrl(url, clientSecret)` | `String` | The checked hosted page of the session (adds `lang=` with `locale`). |
| `suspend openHostedPage(url, clientSecret, launcher)` | `String` | Same, then opens it with your launcher. |

Helpers: `sessionIdFromClientSecret`, `KEMYPAY_LOCALES`, `normalizeKemyPayLocale`, `KEMYPAY_VERSION`,
`PaymentSession.isFinal` / `isPaid` / `acceptsCrypto` / `acceptsMobileMoney`, `KemyPayAndroid.appLanguage(context)`.

Enums (`PaymentSessionStatus`, `PaymentAttemptStatus`, `PaymentMethod`, `CryptoPaymentStatus`, `KemyPayMode`) have an
`UNKNOWN` value: a status added by the API later never breaks your app. Each keeps the API string in `.value`.

### Your own HTTP client

```kotlin
class OkHttpKemyPayClient(private val ok: OkHttpClient) : KemyPayHttpClient {
    override suspend fun execute(request: KemyPayHttpRequest) = withContext(Dispatchers.IO) {
        val body = request.body?.toRequestBody("application/json".toMediaType())
        ok.newCall(Request.Builder().url(request.url).method(request.method, body).headers(request.headers.toHeaders()).build())
            .execute().use { KemyPayHttpResponse(it.code, it.headers.toMultimap(), it.body?.bytes() ?: ByteArray(0)) }
    }
}
val kemypay = KemyPayAndroid.create(context, "pk_test_fake_…", KemyPayOptions(httpClient = OkHttpKemyPayClient(okHttp)))
```

Throw an `IOException` when no answer was received. Do not follow redirects. The SDK still never retries a POST.

## Security

- **Never ship a secret key (`sk_…`) in an app.** Anyone can extract it from the APK. The SDK refuses it, and the
  public endpoints refuse it too. If one was ever shipped, revoke it in Developers → API keys.
- **The amount is fixed by your server.** The app only chooses how to pay.
- **The `client_secret` travels in a header** (`X-Client-Secret`), never in a URL. It opens one session for 15 minutes.
- **Confirm on your server.** Fulfil orders from the signed webhook (or a server-side read), never from the app alone.
- **No storage, no logs, no redirects.** Each call carries a new `X-Request-ID`, `X-KemyPay-Client: kemypay-android/<version>`
  and `User-Agent: KemyPay-SDK/kotlin/<version>`.

## Modules and building from source

| Module | Artifact | What it is |
|---|---|---|
| `kemypay-core` | `com.kemypay:kemypay-android-core` | The whole client in pure Kotlin/JVM: keys, HTTP, models, errors, polling, hosted page check. Tested on any JVM. |
| `kemypay-android` | `com.kemypay:kemypay-android` | Thin Android layer: `KemyPayCustomTabs`, `KemyPayAndroid` (app language). Depends on the core. |
| `examples/server` | — | Acme Shop merchant server (Kotlin, JDK HTTP server). |
| `examples/android-app` | — | Acme Shop app (Jetpack Compose). |

```bash
./gradlew test   # core + example server tests, on any JDK 17 (no Android SDK needed)
```

With an Android SDK installed (`ANDROID_HOME` or `local.properties`), the Android module and the example app are part of
the build too (open the folder in Android Studio).

## Links and support

- Documentation: [docs.kemypay.com](https://docs.kemypay.com) — [Payment sessions](https://docs.kemypay.com/guides/payment-sessions),
  [Webhooks](https://docs.kemypay.com/guides/webhooks), [Test your integration](https://docs.kemypay.com/guides/checkout/testing),
  [Go live](https://docs.kemypay.com/guides/checkout/go-live)
- Example: [examples](examples)
- Browser library: [kemypay.js](https://github.com/Kemypay/kemypay-js) · Flutter: [kemypay-flutter](https://github.com/Kemypay/kemypay-flutter) · React Native: [kemypay-react-native](https://github.com/Kemypay/kemypay-react-native)
- Email: [hi@kemypay.com](mailto:hi@kemypay.com) — include the `requestId` of the failing call.

## License

[MIT](LICENSE) © Kemite Group, LLC
