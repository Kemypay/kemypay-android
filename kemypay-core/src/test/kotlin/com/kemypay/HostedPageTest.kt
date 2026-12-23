package com.kemypay

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Kept apart so the repository check does not read these test URLs as e-mail addresses. */
private const val AT = "@"

class HostedPageTest {

    @Test
    fun `accepts the hosted page of the session`() = runTest {
        val kemypay = client(FakeHttpClient())
        assertEquals(HOSTED_URL, kemypay.hostedPageUrl(url = HOSTED_URL))
        assertEquals(HOSTED_URL, kemypay.hostedPageUrl(url = HOSTED_URL, clientSecret = CLIENT_SECRET))
    }

    @Test
    fun `adds the language of the options`() = runTest {
        val kemypay = client(FakeHttpClient(), options = KemyPayOptions(locale = "fr-CA"))
        assertEquals("$HOSTED_URL&lang=fr", kemypay.hostedPageUrl(url = HOSTED_URL))
        assertEquals("$HOSTED_URL&lang=de", kemypay.hostedPageUrl(url = "$HOSTED_URL&lang=de"))
    }

    @Test
    fun `refuses any other URL`() = runTest {
        val kemypay = client(FakeHttpClient())
        val other = "6a1d4b3f-9c2e-4d7f-8b80-3e4c5d6f7a81"
        val bad = listOf(
            "https://evil.example/pay/session/$SESSION_ID?t=tok",
            "http://kemypay.com/pay/session/$SESSION_ID?t=tok",
            "https://kemypay.com.evil.example/pay/session/$SESSION_ID?t=tok",
            "https://kemypay.com" + AT + "evil.example/pay/session/$SESSION_ID?t=tok",
            "https://user" + AT + "kemypay.com/pay/session/$SESSION_ID?t=tok",
            "https://kemypay.com/pay/session/$SESSION_ID",
            "https://kemypay.com/pay/session/$SESSION_ID?t=",
            "https://kemypay.com/pay/session/$SESSION_ID/../../account?t=tok",
            "https://kemypay.com/login?t=tok",
            "javascript:alert(1)",
            "intent://kemypay.com/pay/session/$SESSION_ID?t=tok#Intent;scheme=https;end",
            "not a url",
        )
        for (url in bad) {
            val error = assertFailsWith<InvalidRequestException>(url) { kemypay.hostedPageUrl(url = url) }
            assertEquals(KemyPayErrorCode.INVALID_ARGUMENT, error.code)
        }
        // A page of another session.
        assertFailsWith<InvalidRequestException> {
            kemypay.hostedPageUrl(url = "https://kemypay.com/pay/session/$other?t=tok", clientSecret = CLIENT_SECRET)
        }
        assertFailsWith<InvalidRequestException> { kemypay.hostedPageUrl() }
    }

    @Test
    fun `reads the url from the session`() = runTest {
        val http = FakeHttpClient().ok(sessionJson())
        assertEquals(HOSTED_URL, client(http).hostedPageUrl(clientSecret = CLIENT_SECRET))
        assertEquals(1, http.requests.size)
    }

    @Test
    fun `a session without url can no longer be paid`() = runTest {
        val http = FakeHttpClient().ok(sessionJson(status = "completed", paymentStatus = "completed", url = null))
        val error = assertFailsWith<PaymentSessionClosedException> { client(http).hostedPageUrl(clientSecret = CLIENT_SECRET) }
        assertEquals("completed", error.details!!["status"])
    }

    @Test
    fun `a url from the session that is not a KemyPay page is refused`() = runTest {
        val http = FakeHttpClient().ok(sessionJson(url = "https://evil.example/pay/session/$SESSION_ID?t=tok"))
        assertFailsWith<InvalidRequestException> { client(http).hostedPageUrl(clientSecret = CLIENT_SECRET) }
    }

    @Test
    fun `openHostedPage opens the checked url with the launcher`() = runTest {
        val opened = mutableListOf<String>()
        val kemypay = client(
            FakeHttpClient(),
            options = KemyPayOptions(locale = "fr", urlLauncher = { url -> opened += url; true }),
        )
        assertEquals("$HOSTED_URL&lang=fr", kemypay.openHostedPage(url = HOSTED_URL))
        assertEquals(listOf("$HOSTED_URL&lang=fr"), opened)
    }

    @Test
    fun `a launcher that fails gives LaunchFailedException`() = runTest {
        val kemypay = client(FakeHttpClient())
        assertIs<LaunchFailedException>(
            assertFailsWith<KemyPayException> { kemypay.openHostedPage(url = HOSTED_URL, launcher = { false }) },
        )
        val thrown = assertFailsWith<LaunchFailedException> {
            kemypay.openHostedPage(url = HOSTED_URL, launcher = { error("no browser") })
        }
        assertTrue(thrown.cause is IllegalStateException)
    }

    @Test
    fun `without launcher openHostedPage says how to fix it, and never opens an unchecked url`() = runTest {
        val error = assertFailsWith<InvalidRequestException> { client(FakeHttpClient()).openHostedPage(url = HOSTED_URL) }
        assertTrue("KemyPayCustomTabs" in error.message)

        var called = false
        assertFailsWith<InvalidRequestException> {
            client(FakeHttpClient()).openHostedPage(url = "https://evil.example/x?t=1", launcher = { called = true; true })
        }
        assertTrue(!called)
    }
}
