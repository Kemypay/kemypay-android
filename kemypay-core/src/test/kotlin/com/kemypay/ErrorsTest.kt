package com.kemypay

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ErrorsTest {

    private suspend fun errorFor(http: FakeHttpClient): KemyPayException =
        assertFailsWith<KemyPayException> {
            client(http, options = KemyPayOptions(maxRetries = 0))
                .payWithMobileMoney(CLIENT_SECRET, MobileMoneyPaymentParams("CMR", "MTN_CMR", "670000789"))
        }

    @Test
    fun `validation errors carry the field messages`() = runTest {
        val error = errorFor(
            FakeHttpClient().error(422, "VALIDATION_ERROR", "Invalid fields.", """{"phone_number":"Not a valid number for Cameroon."}"""),
        )
        assertIs<InvalidRequestException>(error)
        assertEquals(422, error.status)
        assertEquals("req_api_err", error.requestId)
        assertEquals(mapOf("phone_number" to "Not a valid number for Cameroon."), error.fieldErrors)
        assertFalse(error.isTemporary)
    }

    @Test
    fun `a closed session has its own class`() = runTest {
        val error = errorFor(
            FakeHttpClient().error(409, "PAYMENT_SESSION_CLOSED", "Paid.", """{"status":"completed","reason":"money_received"}"""),
        )
        assertIs<PaymentSessionClosedException>(error)
        assertIs<InvalidRequestException>(error)
        assertEquals("money_received", error.details!!["reason"])
    }

    @Test
    fun `each status maps to its class`() = runTest {
        assertIs<AuthenticationException>(errorFor(FakeHttpClient().error(401, "AUTHENTICATION_FAILED")))
        assertIs<PermissionException>(errorFor(FakeHttpClient().error(403, "CRYPTO_NOT_ENABLED")))
        assertIs<RateLimitException>(errorFor(FakeHttpClient().error(429, "RATE_LIMIT_EXCEEDED", details = """{"retry_after":"7"}""")))
            .also { assertEquals(7L, it.retryAfter) }
        assertIs<ApiException>(errorFor(FakeHttpClient().error(500, "INTERNAL_ERROR"))).also { assertTrue(it.isTemporary) }
        assertIs<InvalidRequestException>(errorFor(FakeHttpClient().error(409, "VALIDATION_ERROR", details = """{"status":"in_progress"}""")))
    }

    @Test
    fun `an answer that is not the KemyPay envelope is an API_ERROR with the request id of the header`() = runTest {
        val error = errorFor(FakeHttpClient().reply(502, "<html>Bad gateway</html>", mapOf("x-request-id" to listOf("req_header_1"))))
        assertIs<ApiException>(error)
        assertEquals(KemyPayErrorCode.API_ERROR, error.code)
        assertEquals(502, error.status)
        assertEquals("req_header_1", error.requestId)
    }

    @Test
    fun `without any id the error carries the id the SDK sent`() = runTest {
        val http = FakeHttpClient().reply(500, "")
        val error = errorFor(http)
        assertEquals(http.requests.single().headers["X-Request-ID"], error.requestId)
    }

    @Test
    fun `no key and no client secret in any error`() = runTest {
        val errors = listOf(
            errorFor(FakeHttpClient().error(401, "INVALID_CLIENT_SECRET")),
            errorFor(FakeHttpClient().networkError()),
            errorFor(FakeHttpClient().reply(500, "oops")),
        )
        for (error in errors) {
            val text = error.toString() + error.message + error.details
            assertFalse(PK_TEST in text)
            assertFalse(CLIENT_SECRET in text)
        }
    }

    @Test
    fun `toString is readable`() {
        val error = KemyPayException.of("VALIDATION_ERROR", "Invalid fields.", 422, "req_1")
        assertEquals("InvalidRequestException(VALIDATION_ERROR, HTTP 422): Invalid fields. [request id req_1]", error.toString())
    }
}
