# Changelog

## 0.1.0 — 2026-12-23

First version of the KemyPay Android SDK.

- `com.kemypay:kemypay-android-core` (pure Kotlin/JVM) and `com.kemypay:kemypay-android` (Android layer).
- `KemyPay("pk_…")`: publishable keys only; any `sk_…` key is refused at once (`SECRET_KEY_IN_BROWSER`).
- Crypto, worldwide: `getCryptoOptions`, `payWithCrypto` (address, exact amount, memo, wallet link, QR code).
- Mobile money: `payWithMobileMoney` (never retried automatically).
- `retrieveSession`; `pollSession` as a Kotlin `Flow` (interval, timeout, `stopOnFailure`, rides out network errors,
  5xx and rate limits, stops when its coroutine is cancelled) and `awaitSession`.
- Hosted payment page: `hostedPageUrl` and `openHostedPage`, checked against `https://kemypay.com/pay/session/<id>`;
  `KemyPayCustomTabs.launcher(activity)` opens it in a Custom Tab; `KemyPayAndroid.create` follows the app language.
- Typed immutable models, amounts as `String`, enums with an `UNKNOWN` value.
- Typed errors: `KemyPayException` (stable `code`, `status`, `requestId`, `details`, `fieldErrors`, `retryAfter`) and
  its subclasses `AuthenticationException`, `PermissionException`, `InvalidRequestException`,
  `PaymentSessionClosedException`, `RateLimitException`, `ApiConnectionException`, `ApiException`,
  `LaunchFailedException`.
- Reads retried with a growing wait (network errors, timeouts, 5xx, short 429); payments never retried.
- Default transport on `HttpURLConnection` (no dependency, no redirects); plug your own `KemyPayHttpClient` (OkHttp).
- Example: the Acme Shop app (Jetpack Compose) and its Kotlin merchant server with verified webhooks.
