package com.kemypay

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class PollTest {

    private fun TestScope.polling(http: FakeHttpClient): KemyPay =
        client(http).also { it.clock = { currentTime } }

    @Test
    fun `emits each new state once and completes when paid`() = runTest {
        val http = FakeHttpClient()
            .ok(sessionJson())
            .ok(sessionJson()) // same state: not emitted again
            .ok(sessionJson(paymentStatus = "pending", method = "crypto", cryptoStatus = "created"))
            .ok(sessionJson(paymentStatus = "pending", method = "crypto", cryptoStatus = "seen"))
            .ok(sessionJson(status = "completed", paymentStatus = "completed", method = "crypto", cryptoStatus = "paid"))

        val states = polling(http).pollSession(CLIENT_SECRET).toList()

        assertEquals(4, states.size)
        assertEquals(CryptoPaymentStatus.SEEN, states[2].payment.crypto!!.status)
        assertTrue(states.last().isPaid && states.last().isFinal)
        assertEquals(5, http.requests.size)
        assertEquals(16_000, currentTime, "4 waits of 4 seconds")
    }

    @Test
    fun `awaitSession returns the final state`() = runTest {
        val http = FakeHttpClient().ok(sessionJson()).ok(sessionJson(status = "expired", url = null))
        val last = polling(http).awaitSession(CLIENT_SECRET)
        assertEquals(PaymentSessionStatus.EXPIRED, last.status)
    }

    @Test
    fun `rides out network errors, 5xx and rate limits`() = runTest {
        val http = FakeHttpClient()
            .networkError().networkError().networkError() // one read = 3 attempts (2 retries)
            .error(429, "RATE_LIMIT_EXCEEDED", details = """{"retry_after":30}""")
            .ok(sessionJson(status = "completed", paymentStatus = "completed", method = "mobile_money"))

        val kemypay = polling(http)
        val start = currentTime
        val last = kemypay.awaitSession(CLIENT_SECRET)

        assertTrue(last.isPaid)
        // 0.5 s + 1 s of retries, 4 s of polling, then the 30 s asked by the rate limit.
        assertEquals(35_500, currentTime - start)
    }

    @Test
    fun `stops on a failed mobile money attempt, or keeps going without stopOnFailure`() = runTest {
        val failed = sessionJson(paymentStatus = "failed", method = "mobile_money", failureReason = "Not enough money.")
        val stopping = FakeHttpClient().ok(failed)
        val last = polling(stopping).awaitSession(CLIENT_SECRET)
        assertEquals("Not enough money.", last.payment.failureReason)

        val going = FakeHttpClient().ok(failed).ok(sessionJson(status = "completed", paymentStatus = "completed"))
        val states = polling(going).pollSession(CLIENT_SECRET, stopOnFailure = false).toList()
        assertEquals(2, states.size)
    }

    @Test
    fun `other errors are thrown at once`() = runTest {
        val http = FakeHttpClient().error(401, "INVALID_CLIENT_SECRET")
        assertFailsWith<AuthenticationException> { polling(http).awaitSession(CLIENT_SECRET) }
    }

    @Test
    fun `gives up after the timeout`() = runTest {
        val http = FakeHttpClient()
        repeat(10) { http.ok(sessionJson()) }
        val error = assertFailsWith<ApiConnectionException> {
            polling(http).awaitSession(CLIENT_SECRET, interval = 10.seconds, timeout = 1.minutes)
        }
        assertEquals(KemyPayErrorCode.TIMEOUT, error.code)
        assertEquals(7, http.requests.size, "reads at 0, 10, 20, 30, 40, 50 and 60 s")
    }

    @Test
    fun `the interval is at least 2 seconds`() = runTest {
        val http = FakeHttpClient().ok(sessionJson()).ok(sessionJson(status = "cancelled", url = null))
        polling(http).awaitSession(CLIENT_SECRET, interval = 1.seconds)
        assertEquals(2_000, currentTime)
    }

    @Test
    fun `cancelling the collector stops polling`() = runTest {
        val http = FakeHttpClient()
        repeat(3) { http.ok(sessionJson()) }
        val kemypay = polling(http)
        val job = launch { kemypay.pollSession(CLIENT_SECRET).collect {} }
        advanceTimeBy(5_000)
        job.cancel()
        advanceTimeBy(60_000)
        assertEquals(2, http.requests.size)
    }

    @Test
    fun `an invalid client_secret fails before any call`() = runTest {
        val http = FakeHttpClient()
        assertFailsWith<AuthenticationException> { polling(http).pollSession("nope").toList() }
        assertTrue(http.requests.isEmpty())
    }
}
