package com.kemypay

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/** Default API base URL (the same for live and test keys). */
public const val KEMYPAY_DEFAULT_API_BASE: String = "https://api.kemypay.com/v1"

/** Default origins accepted for the hosted payment page. */
public val KEMYPAY_DEFAULT_CHECKOUT_ORIGINS: List<String> = listOf("https://kemypay.com")

/**
 * Opens a URL for your app: a Custom Tab (see `KemyPayCustomTabs` in `com.kemypay:kemypay-android`), a WebView, or the
 * browser. Return false (or throw) when the URL could not be opened.
 */
public fun interface KemyPayUrlLauncher {
    /** Opens [url]; returns false when it could not be opened. */
    public suspend fun open(url: String): Boolean
}

/** Options of a [KemyPay] client. Every value has a sensible default. */
public data class KemyPayOptions(
    /**
     * Language of country names, messages and the hosted page: one of [KEMYPAY_LOCALES] (`pt-BR` is read as `pt`).
     * Unsupported or null: English. The Android module fills it with the language of the app.
     */
    val locale: String? = null,
    /** API base URL. `https://` only (`http://localhost`, `127.0.0.1` and `10.0.2.2` are accepted for local tests). */
    val apiBase: String = KEMYPAY_DEFAULT_API_BASE,
    /** Origins allowed by [KemyPay.openHostedPage] and [KemyPay.hostedPageUrl]. Keep the default. */
    val checkoutOrigins: List<String> = KEMYPAY_DEFAULT_CHECKOUT_ORIGINS,
    /** Timeout of one HTTP attempt. Default 30 seconds. */
    val timeout: Duration = 30.seconds,
    /**
     * Retries of idempotent reads (GET) on network errors, timeouts, 5xx and short rate limits. Payments (POST) are
     * never retried automatically. Default 2.
     */
    val maxRetries: Int = 2,
    /**
     * Longest wait between two retries (the wait doubles from 500 ms up to this value). A rate limit asking to wait
     * longer than this is not retried: the error is thrown to you. Default 8 seconds.
     */
    val maxRetryDelay: Duration = 8.seconds,
    /** Opens the hosted payment page (see [KemyPay.openHostedPage]). The core module depends on no browser. */
    val urlLauncher: KemyPayUrlLauncher? = null,
    /** Your own HTTP transport (OkHttp, proxy, certificate pinning, tests). Default: [HttpUrlConnectionClient]. */
    val httpClient: KemyPayHttpClient? = null,
)

private const val PUBLISHABLE_TEST = "pk_test_"
private const val PUBLISHABLE_LIVE = "pk_live_"
private const val SECRET_PREFIX = "sk_"
private val DEFAULT_POLL_INTERVAL = 4.seconds
private val MIN_POLL_INTERVAL = 2.seconds
private val DEFAULT_POLL_TIMEOUT = 1.hours
private val DEFAULT_RATE_LIMIT_WAIT = 5.seconds

/** `<session id>_secret_<expiry>_<signature>` (format of the API). */
private val CLIENT_SECRET_PATTERN = Regex(
    "^([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})_secret_(\\d{9,11})_([A-Za-z0-9_-]{43})$",
)
private val HOSTED_PAGE_PATH = Regex(
    "^/pay/session/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$",
)
private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "[::1]", "::1", "10.0.2.2")

/**
 * Id of the session a `client_secret` belongs to (no network call).
 *
 * @throws AuthenticationException `INVALID_CLIENT_SECRET` if the string is not a `client_secret`.
 */
public fun sessionIdFromClientSecret(clientSecret: String): String {
    val match = CLIENT_SECRET_PATTERN.find(clientSecret.trim())
        ?: throw KemyPayException.of(
            code = KemyPayErrorCode.INVALID_CLIENT_SECRET,
            message = "This is not a payment session client_secret. Pass the `client_secret` your server received " +
                "when it created the session, unchanged.",
        )
    return match.groupValues[1]
}

/**
 * The KemyPay client of your app, bound to one **publishable** key.
 *
 * ```kotlin
 * val kemypay = KemyPay("pk_test_…")
 * val session = kemypay.retrieveSession(clientSecret)
 * ```
 *
 * Your server creates the payment session with its secret key and gives the app the session's `client_secret`; the
 * app shows and pays that one session. A secret key (`sk_…`) is refused at once. Every call is a `suspend` function:
 * call it from `viewModelScope` or `lifecycleScope`, and cancelling the scope cancels the call. One instance can be
 * shared by the whole app; it holds no state besides its settings.
 *
 * @throws AuthenticationException `SECRET_KEY_IN_BROWSER` for any `sk_…` key, `INVALID_PUBLISHABLE_KEY` otherwise.
 */
public class KemyPay @JvmOverloads constructor(
    publishableKey: String,
    options: KemyPayOptions = KemyPayOptions(),
) {
    private val key: String = publishableKey.trim()

    /** [KemyPayMode.TEST] for a `pk_test_` key, [KemyPayMode.LIVE] for a `pk_live_` key. */
    public val mode: KemyPayMode = checkKey(key)

    /** API base URL, without a trailing slash. */
    public val apiBase: String = normalizeApiBase(options.apiBase)

    /** Language sent to KemyPay (one of [KEMYPAY_LOCALES]), or null for English. */
    public val locale: String? = normalizeKemyPayLocale(options.locale)

    private val checkoutOrigins: List<String> = options.checkoutOrigins.map { it.trim().trimEnd('/') }
    private val urlLauncher: KemyPayUrlLauncher? = options.urlLauncher
    private val http = HttpSettings(
        client = options.httpClient ?: HttpUrlConnectionClient(),
        timeout = if (options.timeout.isPositive()) options.timeout else 30.seconds,
        maxRetries = options.maxRetries.coerceAtLeast(0),
        retryBaseDelay = DEFAULT_RETRY_BASE_DELAY,
        maxRetryDelay = if (options.maxRetryDelay.isNegative()) Duration.ZERO else options.maxRetryDelay,
    )

    /** Current time in milliseconds, for the deadline of [pollSession]. Replaced by the SDK's own tests (virtual time). */
    internal var clock: () -> Long = System::currentTimeMillis

    /**
     * Reads the session: amount, currency, merchant, methods, payment status, mobile money countries and operators,
     * hosted page `url`. Retried automatically on temporary errors.
     */
    public suspend fun retrieveSession(clientSecret: String): PaymentSession {
        val result = sendRequest(http, "GET", url(clientSecret, "", withLocale = true), headers(clientSecret))
        return parseData(result, ::parseSession)
    }

    /**
     * Cryptos and networks open for this session (with the network fee of each), the session amount in USD, and the
     * crypto payment already opened, if any. Retried automatically on temporary errors.
     */
    public suspend fun getCryptoOptions(clientSecret: String): CryptoOptions {
        val result = sendRequest(http, "GET", url(clientSecret, "/crypto", withLocale = false), headers(clientSecret))
        return parseData(result, ::parseCryptoOptions)
    }

    /**
     * Opens (or returns, for the same choice) the crypto payment of the session: address, exact amount (network fee
     * included), memo, wallet link, QR code, deadline (30 minutes at most). The customer can switch crypto until money
     * arrives.
     *
     * Never retried automatically: on a network error, call [getCryptoOptions] to see whether it was opened.
     */
    public suspend fun payWithCrypto(clientSecret: String, params: CryptoPaymentParams): CryptoPayment {
        val body = buildJsonObject {
            put("currency", requireText(params.currency, "currency").uppercase())
            put("network", requireText(params.network, "network").uppercase())
        }
        val result = sendRequest(http, "POST", url(clientSecret, "/crypto", withLocale = false), headers(clientSecret), body)
        return parseData(result, ::parseCryptoPayment)
    }

    /**
     * Sends the mobile money payment request to the customer's phone. The customer approves it there (PIN): follow it
     * with [pollSession].
     *
     * Never retried automatically (it would ring the phone twice). On a network error, read the session: a `pending`
     * payment means the request reached the phone.
     */
    public suspend fun payWithMobileMoney(clientSecret: String, params: MobileMoneyPaymentParams): PaymentState {
        val body = buildJsonObject {
            put("country", requireText(params.country, "country").uppercase())
            put("operator", requireText(params.operator, "operator"))
            put("phone_number", requireText(params.phone, "phone"))
        }
        val result = sendRequest(
            http,
            "POST",
            url(clientSecret, "/mobile-money", withLocale = true),
            headers(clientSecret),
            body,
        )
        return parseData(result, ::parsePaymentState)
    }

    /**
     * Follows the session: a cold [Flow] that reads it every [interval] (default 4 s, minimum 2 s), emits every new
     * state (the first one included), and completes after emitting a final one — paid, expired or cancelled — and, by
     * default ([stopOnFailure]), a failed mobile money attempt, so you can show the reason and let the customer retry.
     *
     * ```kotlin
     * viewModelScope.launch {
     *     kemypay.pollSession(clientSecret).collect { session -> _state.value = session }
     * }
     * ```
     *
     * Network errors, 5xx and rate limits do not stop it (it waits `retry_after`); anything else (wrong key, invalid
     * `client_secret`…) is thrown by `collect`. It gives up after [timeout] (default 1 hour) with a `TIMEOUT`
     * [ApiConnectionException]. Cancelling the collecting coroutine stops it at once (no request is left running).
     */
    @JvmOverloads
    public fun pollSession(
        clientSecret: String,
        interval: Duration = DEFAULT_POLL_INTERVAL,
        timeout: Duration = DEFAULT_POLL_TIMEOUT,
        stopOnFailure: Boolean = true,
    ): Flow<PaymentSession> = flow {
        sessionIdFromClientSecret(clientSecret)
        val every = if (interval < MIN_POLL_INTERVAL) MIN_POLL_INTERVAL else interval
        val deadline = clock() + timeout.inWholeMilliseconds
        var lastKey: String? = null

        while (true) {
            var wait = every
            val session = try {
                retrieveSession(clientSecret)
            } catch (error: KemyPayException) {
                if (error.code == KemyPayErrorCode.RATE_LIMIT_EXCEEDED) {
                    val asked = error.retryAfter?.seconds ?: DEFAULT_RATE_LIMIT_WAIT
                    if (asked > wait) wait = asked
                } else if (!error.isTemporary) {
                    throw error
                }
                null
            }
            // Emitted outside the try: an exception thrown by the collector is never swallowed here.
            if (session != null) {
                val key = listOf(
                    session.status.value,
                    session.payment.status.value,
                    session.payment.method?.value,
                    session.payment.failureReason,
                    session.payment.crypto?.status?.value,
                ).joinToString("|")
                if (key != lastKey) {
                    lastKey = key
                    emit(session)
                }
                if (session.isFinal || (stopOnFailure && session.payment.status == PaymentAttemptStatus.FAILED)) {
                    return@flow
                }
            }
            if (clock() + wait.inWholeMilliseconds > deadline) {
                throw KemyPayException.of(
                    code = KemyPayErrorCode.TIMEOUT,
                    message = "The payment session did not reach a final status in time. Read it again from your " +
                        "server.",
                )
            }
            delay(wait)
        }
    }

    /**
     * Same as [pollSession], but suspends until the end and returns the last state only (paid, expired, cancelled,
     * or a failed mobile money attempt with [stopOnFailure]).
     */
    @JvmOverloads
    public suspend fun awaitSession(
        clientSecret: String,
        interval: Duration = DEFAULT_POLL_INTERVAL,
        timeout: Duration = DEFAULT_POLL_TIMEOUT,
        stopOnFailure: Boolean = true,
    ): PaymentSession = pollSession(clientSecret, interval, timeout, stopOnFailure).last()

    /**
     * The hosted payment page of a session, checked: only a KemyPay page of this session (allowed origin, path
     * `/pay/session/<id>`, access token `t`) is returned, never an arbitrary URL.
     *
     * Pass the session's [url] (returned to your server when it created the session), or its [clientSecret] (the `url`
     * is then read from the session), or both (the page must then belong to that session). Adds `lang=` when
     * [KemyPayOptions.locale] is set. Use it to open the page in a WebView yourself; [openHostedPage] does the same and
     * opens it.
     *
     * @throws InvalidRequestException `INVALID_ARGUMENT` if the URL is not a KemyPay hosted page of the session.
     * @throws PaymentSessionClosedException if the session can no longer be paid (no `url` any more).
     */
    public suspend fun hostedPageUrl(url: String? = null, clientSecret: String? = null): String {
        if (url != null) {
            val sessionId = clientSecret?.let { sessionIdFromClientSecret(it) }
            return checkedHostedUrl(requireText(url, "url"), sessionId)
        }
        if (clientSecret == null) throw invalid("Pass the session `url` or its `clientSecret`.")
        val sessionId = sessionIdFromClientSecret(clientSecret)
        val session = retrieveSession(clientSecret)
        val pageUrl = session.url
        if (pageUrl.isNullOrEmpty()) {
            throw KemyPayException.of(
                code = KemyPayErrorCode.PAYMENT_SESSION_CLOSED,
                message = "This payment session can no longer be paid (${session.status.value}). Create a new one " +
                    "on your server.",
                details = mapOf("status" to session.status.value),
            )
        }
        return checkedHostedUrl(pageUrl, sessionId)
    }

    /**
     * Opens the KemyPay hosted payment page of the session with your URL launcher ([launcher], or
     * [KemyPayOptions.urlLauncher]; on Android, `KemyPayCustomTabs`). The page offers every method your server allowed,
     * in the customer's language. Returns the URL that was opened.
     *
     * The SDK checks the URL first (see [hostedPageUrl]). Always confirm the payment on your server (webhook or
     * `GET /v1/payment-sessions/{id}`), or follow it with [pollSession], never with the page closing alone.
     *
     * @throws LaunchFailedException if the launcher returned false or threw.
     */
    public suspend fun openHostedPage(
        url: String? = null,
        clientSecret: String? = null,
        launcher: KemyPayUrlLauncher? = null,
    ): String {
        val open = launcher ?: urlLauncher
            ?: throw invalid(
                "No URL launcher: pass `urlLauncher` in KemyPayOptions (on Android: KemyPayCustomTabs.launcher(context)), " +
                    "or `launcher` to openHostedPage().",
            )
        val target = hostedPageUrl(url, clientSecret)
        val opened = try {
            open.open(target)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (cause: Exception) {
            throw LaunchFailedException("Your URL launcher could not open the hosted payment page.", cause)
        }
        if (!opened) throw LaunchFailedException("Your URL launcher could not open the hosted payment page.")
        return target
    }

    /** Never prints the key. */
    override fun toString(): String = "KemyPay(mode=${mode.value}, apiBase=$apiBase)"

    // ── Internals ──

    private fun headers(clientSecret: String): Map<String, String> = mapOf(
        "Authorization" to "Bearer $key",
        "X-Client-Secret" to clientSecret.trim(),
    )

    private fun url(clientSecret: String, suffix: String, withLocale: Boolean): String {
        val id = sessionIdFromClientSecret(clientSecret)
        val query = if (withLocale && locale != null) "?locale=" + URLEncoder.encode(locale, "UTF-8") else ""
        return "$apiBase/public/payment-sessions/$id$suffix$query"
    }

    private fun checkedHostedUrl(raw: String, sessionId: String?): String {
        val invalid = invalid(
            "`url` must be the session `url` returned by the API (https://kemypay.com/pay/session/…?t=…).",
        )
        val target = try {
            URI(raw.trim())
        } catch (_: URISyntaxException) {
            throw invalid
        }
        val scheme = target.scheme?.lowercase() ?: throw invalid
        val host = target.host?.lowercase() ?: throw invalid
        if (target.rawUserInfo != null || target.isOpaque) throw invalid
        val origin = "$scheme://$host" + if (target.port != -1) ":${target.port}" else ""
        val path = HOSTED_PAGE_PATH.find(target.rawPath ?: "") ?: throw invalid
        val query = parseQuery(target.rawQuery)
        val token = query["t"]
        if (origin !in checkoutOrigins || token.isNullOrEmpty() || (sessionId != null && path.groupValues[1] != sessionId)) {
            throw invalid
        }
        val clean = raw.trim()
        // Language chosen in the options: the hosted page opens in it (when it offers it).
        if (locale == null || query.containsKey("lang")) return clean
        val (beforeFragment, fragment) = clean.split('#', limit = 2).let { it[0] to it.getOrNull(1) }
        return beforeFragment + "&lang=" + URLEncoder.encode(locale, "UTF-8") + (fragment?.let { "#$it" } ?: "")
    }
}

private fun parseQuery(raw: String?): Map<String, String> {
    if (raw.isNullOrEmpty()) return emptyMap()
    return raw.split('&').filter { it.isNotEmpty() }.associate { part ->
        val name = part.substringBefore('=')
        val value = if ('=' in part) part.substringAfter('=') else ""
        URLDecoder.decode(name, "UTF-8") to URLDecoder.decode(value, "UTF-8")
    }
}

private fun invalid(message: String): KemyPayException =
    KemyPayException.of(code = KemyPayErrorCode.INVALID_ARGUMENT, message = message)

private fun requireText(value: String, name: String): String {
    val text = value.trim()
    if (text.isEmpty()) throw invalid("`$name` is required.")
    return text
}

private fun checkKey(key: String): KemyPayMode {
    if (key.isEmpty()) {
        throw KemyPayException.of(
            code = KemyPayErrorCode.INVALID_PUBLISHABLE_KEY,
            message = "Pass your publishable key: KemyPay(\"pk_test_…\"). Find it in Developers → API keys.",
        )
    }
    if (key.startsWith(SECRET_PREFIX)) {
        throw KemyPayException.of(
            code = KemyPayErrorCode.SECRET_KEY_IN_BROWSER,
            message = "Never put your secret key (sk_…) in a mobile app: anyone can extract it from the APK. Use your " +
                "publishable key (pk_…) here, keep the secret key on your server, and revoke this secret key if it " +
                "was ever shipped or published.",
        )
    }
    if (key.startsWith(PUBLISHABLE_TEST)) return KemyPayMode.TEST
    if (key.startsWith(PUBLISHABLE_LIVE)) return KemyPayMode.LIVE
    throw KemyPayException.of(
        code = KemyPayErrorCode.INVALID_PUBLISHABLE_KEY,
        message = "A publishable key starts with pk_test_ or pk_live_. Find it in Developers → API keys.",
    )
}

private fun normalizeApiBase(value: String): String {
    val base = value.trim().trimEnd('/')
    val uri = try {
        URI(base)
    } catch (_: URISyntaxException) {
        throw invalid("`apiBase` is not a valid URL.")
    }
    val host = uri.host
    if (uri.scheme == null || host.isNullOrEmpty()) throw invalid("`apiBase` is not a valid URL.")
    val localHttp = uri.scheme == "http" && host in LOCAL_HOSTS
    if (uri.scheme != "https" && !localHttp) throw invalid("`apiBase` must use https://.")
    return base
}
