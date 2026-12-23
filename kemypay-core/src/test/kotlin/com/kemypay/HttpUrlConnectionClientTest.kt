package com.kemypay

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/** The default transport against a local server on 127.0.0.1 (no Internet). */
class HttpUrlConnectionClientTest {
    private lateinit var server: HttpServer
    private val received = mutableMapOf<String, String>()
    private var receivedBody = ""

    @BeforeTest
    fun start() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/v1/public/payment-sessions/$SESSION_ID") { exchange ->
            exchange.requestHeaders.forEach { (name, values) -> received[name.lowercase()] = values.first() }
            received["method"] = exchange.requestMethod
            receivedBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val (status, body) = when {
                exchange.requestURI.path.endsWith("/mobile-money") ->
                    422 to """{"success":false,"error":{"code":"VALIDATION_ERROR","message":"Invalid fields.","details":{"phone_number":"Too short."}},"meta":{"request_id":"req_local_2"}}"""
                exchange.requestURI.path.endsWith("/crypto") -> {
                    exchange.responseHeaders.add("Location", "https://evil.example/steal")
                    302 to ""
                }
                else -> 200 to """{"success":true,"data":${sessionJson()},"meta":{"request_id":"req_local_1"}}"""
            }
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) exchange.responseBody.use { it.write(bytes) } else exchange.close()
        }
        server.start()
    }

    @AfterTest
    fun stop() = server.stop(0)

    private fun kemypay() = KemyPay(
        PK_TEST,
        KemyPayOptions(apiBase = "http://127.0.0.1:${server.address.port}/v1", locale = "fr", maxRetries = 0),
    )

    @Test
    fun `sends the headers and reads the answer`() = runBlocking {
        val session = kemypay().retrieveSession(CLIENT_SECRET)
        assertEquals(SESSION_ID, session.id)
        assertEquals("GET", received["method"])
        assertEquals("Bearer $PK_TEST", received["authorization"])
        assertEquals(CLIENT_SECRET, received["x-client-secret"])
        assertEquals("KemyPay-SDK/kotlin/$KEMYPAY_VERSION", received["user-agent"])
        assertEquals("kemypay-android/$KEMYPAY_VERSION", received["x-kemypay-client"])
    }

    @Test
    fun `sends the JSON body and reads error bodies`() = runBlocking {
        val error = assertFailsWith<InvalidRequestException> {
            kemypay().payWithMobileMoney(CLIENT_SECRET, MobileMoneyPaymentParams("CMR", "MTN_CMR", "67"))
        }
        assertEquals("POST", received["method"])
        assertEquals("application/json", received["content-type"])
        assertEquals("""{"country":"CMR","operator":"MTN_CMR","phone_number":"67"}""", receivedBody)
        assertEquals(mapOf("phone_number" to "Too short."), error.fieldErrors)
        assertEquals("req_local_2", error.requestId)
    }

    @Test
    fun `never follows a redirect`() = runBlocking {
        val error = assertFailsWith<KemyPayException> { kemypay().getCryptoOptions(CLIENT_SECRET) }
        assertIs<ApiException>(error)
        assertEquals(302, error.status)
    }

    @Test
    fun `an unreachable host is a NETWORK_ERROR`() = runBlocking {
        val port = server.address.port
        server.stop(0)
        val error = assertFailsWith<ApiConnectionException> {
            KemyPay(PK_TEST, KemyPayOptions(apiBase = "http://127.0.0.1:$port/v1", maxRetries = 0)).retrieveSession(CLIENT_SECRET)
        }
        assertEquals(KemyPayErrorCode.NETWORK_ERROR, error.code)
    }
}
