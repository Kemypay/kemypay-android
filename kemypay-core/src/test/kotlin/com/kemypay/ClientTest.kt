package com.kemypay

import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class ClientTest {

    // ── Keys and options ──

    @Test
    fun `a secret key is refused at once`() {
        for (key in listOf("sk_test_fake_123", "sk_live_fake_123", "  sk_test_fake_123  ")) {
            val error = assertFailsWith<AuthenticationException> { KemyPay(key) }
            assertEquals(KemyPayErrorCode.SECRET_KEY_IN_BROWSER, error.code)
            assertFalse("fake_123" in error.message, "the key must never appear in an error")
        }
    }

    @Test
    fun `empty or unknown keys are refused`() {
        assertEquals(KemyPayErrorCode.INVALID_PUBLISHABLE_KEY, assertFailsWith<AuthenticationException> { KemyPay("") }.code)
        assertEquals(KemyPayErrorCode.INVALID_PUBLISHABLE_KEY, assertFailsWith<AuthenticationException> { KemyPay("rk_x") }.code)
    }

    @Test
    fun `the mode comes from the key and toString hides it`() {
        val test = KemyPay(PK_TEST)
        assertEquals(KemyPayMode.TEST, test.mode)
        assertEquals(KemyPayMode.LIVE, KemyPay(PK_LIVE).mode)
        assertFalse(PK_TEST in test.toString())
    }

    @Test
    fun `apiBase must be https except local hosts`() {
        assertEquals(KemyPayErrorCode.INVALID_ARGUMENT, assertFailsWith<InvalidRequestException> {
            KemyPay(PK_TEST, KemyPayOptions(apiBase = "http://api.example.com/v1"))
        }.code)
        assertFailsWith<InvalidRequestException> { KemyPay(PK_TEST, KemyPayOptions(apiBase = "not a url")) }
        assertEquals("http://10.0.2.2:8080/v1", KemyPay(PK_TEST, KemyPayOptions(apiBase = "http://10.0.2.2:8080/v1/")).apiBase)
        assertEquals("http://localhost:3000/v1", KemyPay(PK_TEST, KemyPayOptions(apiBase = "http://localhost:3000/v1")).apiBase)
    }

    @Test
    fun `the locale is normalized`() {
        assertEquals("pt", KemyPay(PK_TEST, KemyPayOptions(locale = "pt-BR")).locale)
        assertEquals("zh", normalizeKemyPayLocale("zh_Hans_CN"))
        assertEquals("fil", normalizeKemyPayLocale("FIL"))
        assertNull(normalizeKemyPayLocale("xx-YY"))
        assertEquals(38, KEMYPAY_LOCALES.size)
    }

    @Test
    fun `sessionIdFromClientSecret reads the id and refuses anything else`() {
        assertEquals(SESSION_ID, sessionIdFromClientSecret(CLIENT_SECRET))
        val error = assertFailsWith<AuthenticationException> { sessionIdFromClientSecret("cs_fake") }
        assertEquals(KemyPayErrorCode.INVALID_CLIENT_SECRET, error.code)
        assertEquals(0, error.status)
    }

    // ── retrieveSession ──

    @Test
    fun `retrieveSession sends the right request and reads the session`() = runTest {
        val http = FakeHttpClient().ok(sessionJson())
        val kemypay = client(http, options = KemyPayOptions(locale = "fr"))

        val session = kemypay.retrieveSession(CLIENT_SECRET)

        val request = http.requests.single()
        assertEquals("GET", request.method)
        assertEquals("https://api.kemypay.com/v1/public/payment-sessions/$SESSION_ID?locale=fr", request.url)
        assertEquals("Bearer $PK_TEST", request.headers["Authorization"])
        assertEquals(CLIENT_SECRET, request.headers["X-Client-Secret"])
        assertEquals("kemypay-android/$KEMYPAY_VERSION", request.headers["X-KemyPay-Client"])
        assertEquals("KemyPay-SDK/kotlin/$KEMYPAY_VERSION", request.headers["User-Agent"])
        assertEquals("application/json", request.headers["Accept"])
        assertTrue(request.headers["X-Request-ID"]!!.matches(Regex("^req_[0-9a-f]{24}$")))
        assertNull(request.body)
        assertFalse(CLIENT_SECRET in request.url, "the client_secret never travels in a URL")
        assertFalse(CLIENT_SECRET in request.toString() || PK_TEST in request.toString())

        assertEquals(SESSION_ID, session.id)
        assertEquals("9.00", session.amount)
        assertEquals("USD", session.currency)
        assertEquals(PaymentSessionStatus.OPEN, session.status)
        assertEquals("Acme Shop", session.merchant.name)
        assertEquals(listOf(PaymentMethod.CRYPTO, PaymentMethod.MOBILE_MONEY), session.methods)
        assertTrue(session.acceptsCrypto && session.acceptsMobileMoney)
        assertEquals(Instant.parse("2026-12-23T12:15:00Z"), session.expiresAt)
        assertEquals(KemyPayMode.TEST, session.mode)
        assertEquals(HOSTED_URL, session.url)
        assertEquals(PaymentAttemptStatus.NONE, session.payment.status)
        val cameroon = session.mobileMoneyCountries!!.single()
        assertEquals("237", cameroon.dialCode)
        assertEquals("5100", cameroon.operators[0].total)
        assertNull(cameroon.operators[1].total)
        assertFalse(session.isFinal)
    }

    @Test
    fun `unknown statuses never break the app`() = runTest {
        val http = FakeHttpClient().ok(sessionJson(status = "on_hold", paymentStatus = "something_new"))
        val session = client(http).retrieveSession(CLIENT_SECRET)
        assertEquals(PaymentSessionStatus.UNKNOWN, session.status)
        assertEquals(PaymentAttemptStatus.UNKNOWN, session.payment.status)
    }

    @Test
    fun `an invalid client_secret never reaches the network`() = runTest {
        val http = FakeHttpClient()
        assertFailsWith<AuthenticationException> { client(http).retrieveSession("not-a-secret") }
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun `amounts must be strings or integers, never fractional numbers`() = runTest {
        val integer = client(FakeHttpClient().ok(sessionJson(amount = "5000"))).retrieveSession(CLIENT_SECRET)
        assertEquals("5000", integer.amount)

        val error = assertFailsWith<ApiException> {
            client(FakeHttpClient().ok(sessionJson(amount = "9.1"))).retrieveSession(CLIENT_SECRET)
        }
        assertEquals(KemyPayErrorCode.API_ERROR, error.code)
        assertEquals("req_api_ok", error.requestId)
    }

    // ── Crypto ──

    @Test
    fun `getCryptoOptions lists networks and cryptos`() = runTest {
        val http = FakeHttpClient().ok(CRYPTO_OPTIONS_JSON)
        val options = client(http, options = KemyPayOptions(locale = "fr")).getCryptoOptions(CLIENT_SECRET)
        assertEquals("https://api.kemypay.com/v1/public/payment-sessions/$SESSION_ID/crypto", http.requests.single().url)
        assertEquals("9.00", options.amountUsd)
        assertEquals(listOf("TRON", "BASE"), options.networks.map { it.network })
        assertEquals("0.000300", options.networks[1].cryptos[1].networkFee)
        assertNull(options.payment)
    }

    @Test
    fun `payWithCrypto posts the choice and reads the payment`() = runTest {
        val http = FakeHttpClient().ok(CRYPTO_PAYMENT_JSON)
        val payment = client(http).payWithCrypto(CLIENT_SECRET, CryptoPaymentParams(currency = " usdt ", network = "tron"))

        val request = http.requests.single()
        assertEquals("POST", request.method)
        assertEquals("application/json", request.headers["Content-Type"])
        assertEquals("""{"currency":"USDT","network":"TRON"}""", http.body(0))
        assertEquals("10.000000", payment.amount)
        assertEquals("1.000000", payment.networkFee)
        assertEquals("TXfakeAddressForTests000000000000", payment.address)
        assertEquals(CryptoPaymentStatus.CREATED, payment.status)
        assertNull(payment.memo)
        assertEquals(Instant.parse("2026-12-23T12:30:00Z"), payment.expiresAt)
    }

    @Test
    fun `payWithCrypto refuses empty parameters before any call`() = runTest {
        val http = FakeHttpClient()
        val error = assertFailsWith<InvalidRequestException> {
            client(http).payWithCrypto(CLIENT_SECRET, CryptoPaymentParams(currency = "", network = "TRON"))
        }
        assertEquals(KemyPayErrorCode.INVALID_ARGUMENT, error.code)
        assertTrue(http.requests.isEmpty())
    }

    // ── Mobile money ──

    @Test
    fun `payWithMobileMoney posts country, operator and phone`() = runTest {
        val http = FakeHttpClient().ok("""{"method":"mobile_money","status":"pending","failure_reason":null,"crypto":null}""")
        val state = client(http, options = KemyPayOptions(locale = "en")).payWithMobileMoney(
            CLIENT_SECRET,
            MobileMoneyPaymentParams(country = "cmr", operator = "MTN_CMR", phone = " 670000789 "),
        )
        assertEquals(
            "https://api.kemypay.com/v1/public/payment-sessions/$SESSION_ID/mobile-money?locale=en",
            http.requests.single().url,
        )
        assertEquals("""{"country":"CMR","operator":"MTN_CMR","phone_number":"670000789"}""", http.body(0))
        assertEquals(PaymentMethod.MOBILE_MONEY, state.method)
        assertEquals(PaymentAttemptStatus.PENDING, state.status)
    }

    // ── Retries: GET only ──

    @Test
    fun `reads are retried on 5xx and network errors, with a new request id each time`() = runTest {
        val http = FakeHttpClient().error(503, "INTERNAL_ERROR").networkError().ok(sessionJson())
        val session = client(http).retrieveSession(CLIENT_SECRET)
        assertEquals(SESSION_ID, session.id)
        assertEquals(3, http.requests.size)
        assertEquals(3, http.requests.map { it.headers["X-Request-ID"] }.toSet().size)
    }

    @Test
    fun `reads give up after maxRetries`() = runTest {
        val http = FakeHttpClient().error(500, "INTERNAL_ERROR").error(500, "INTERNAL_ERROR").error(500, "INTERNAL_ERROR")
        val error = assertFailsWith<ApiException> { client(http).retrieveSession(CLIENT_SECRET) }
        assertEquals(500, error.status)
        assertTrue(error.isTemporary)
        assertEquals(3, http.requests.size)
    }

    @Test
    fun `a short rate limit is retried, a long one is thrown`() = runTest {
        val short = FakeHttpClient().error(429, "RATE_LIMIT_EXCEEDED", details = """{"retry_after":1}""").ok(sessionJson())
        client(short).retrieveSession(CLIENT_SECRET)
        assertEquals(2, short.requests.size)

        val long = FakeHttpClient().error(429, "RATE_LIMIT_EXCEEDED", details = """{"retry_after":60}""")
        val error = assertFailsWith<RateLimitException> { client(long).retrieveSession(CLIENT_SECRET) }
        assertEquals(60L, error.retryAfter)
        assertEquals(1, long.requests.size)
    }

    @Test
    fun `client errors are not retried`() = runTest {
        val http = FakeHttpClient().error(401, "INVALID_CLIENT_SECRET")
        assertFailsWith<AuthenticationException> { client(http).retrieveSession(CLIENT_SECRET) }
        assertEquals(1, http.requests.size)
    }

    @Test
    fun `payments are never retried automatically`() = runTest {
        val crypto = FakeHttpClient().error(503, "INTERNAL_ERROR")
        assertFailsWith<ApiException> {
            client(crypto).payWithCrypto(CLIENT_SECRET, CryptoPaymentParams("USDT", "TRON"))
        }
        assertEquals(1, crypto.requests.size)

        val mobile = FakeHttpClient().networkError()
        val error = assertFailsWith<ApiConnectionException> {
            client(mobile).payWithMobileMoney(CLIENT_SECRET, MobileMoneyPaymentParams("CMR", "MTN_CMR", "670000789"))
        }
        assertEquals(KemyPayErrorCode.NETWORK_ERROR, error.code)
        assertEquals(1, mobile.requests.size)
    }

    // ── Timeouts and cancellation ──

    @Test
    fun `an attempt without answer times out`() = runTest {
        val http = FakeHttpClient().hang()
        val kemypay = client(http, options = KemyPayOptions(timeout = 5.seconds, maxRetries = 0))
        val error = assertFailsWith<ApiConnectionException> { kemypay.retrieveSession(CLIENT_SECRET) }
        assertEquals(KemyPayErrorCode.TIMEOUT, error.code)
        assertTrue(error.requestId!!.startsWith("req_"))
    }

    @Test
    fun `cancelling the coroutine cancels the call without a KemyPay error`() = runTest {
        val http = FakeHttpClient().hang()
        val call = async { runCatching { client(http).retrieveSession(CLIENT_SECRET) } }
        advanceTimeBy(1_000)
        call.cancel()
        assertTrue(call.isCancelled)
        assertEquals(1, http.requests.size)
    }

    @Test
    fun `different request ids per call`() = runTest {
        val http = FakeHttpClient().ok(sessionJson()).ok(sessionJson())
        val kemypay = client(http)
        kemypay.retrieveSession(CLIENT_SECRET)
        kemypay.retrieveSession(CLIENT_SECRET)
        assertNotEquals(http.requests[0].headers["X-Request-ID"], http.requests[1].headers["X-Request-ID"])
    }
}
