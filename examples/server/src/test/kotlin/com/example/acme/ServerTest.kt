package com.example.acme

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val WEBHOOK_SECRET = "whsec_fake_acme_shop"
private const val SESSION_ID = "5f0c3a2e-8b1d-4c6e-9a7f-2d3b4c5e6f70"

/** A fake KemyPay API: no network, no real key. */
private class FakeKemyPay : KemyPayApi {
    val calls = mutableListOf<Pair<String, JsonObject?>>()
    var sessionStatus = "open"

    override fun call(method: String, path: String, body: JsonObject?): JsonObject {
        calls += "$method $path" to body
        return buildJsonObject {
            put("id", SESSION_ID)
            put("status", sessionStatus)
            put("client_secret", "${SESSION_ID}_secret_1766401200_fake")
            put("url", "https://kemypay.com/pay/session/$SESSION_ID?t=tok_fake")
            put("expires_at", "2026-12-23T12:15:00Z")
        }
    }
}

class WebhookTest {
    private val body = """{"id":"evt_1","type":"payment_session.completed","mode":"test","data":{"reference":"order-1"}}""".toByteArray()

    @Test
    fun `a genuine delivery is accepted`() {
        val header = KemyPayWebhook.signatureHeaderFor(body, WEBHOOK_SECRET, timestamp = 1_766_401_200)
        val event = KemyPayWebhook.verify(body, header, WEBHOOK_SECRET, now = 1_766_401_260)
        assertEquals("evt_1", event.id)
        assertEquals("payment_session.completed", event.type)
    }

    @Test
    fun `the known vector of the other SDKs is reproduced`() {
        // HMAC-SHA256("1766401200.{}", "whsec_fake_acme_shop"), computed independently.
        val expected = javax.crypto.Mac.getInstance("HmacSHA256").run {
            init(javax.crypto.spec.SecretKeySpec(WEBHOOK_SECRET.toByteArray(), "HmacSHA256"))
            doFinal("1766401200.{}".toByteArray()).joinToString("") { "%02x".format(it) }
        }
        assertEquals(expected, KemyPayWebhook.computeSignature(1_766_401_200, "{}".toByteArray(), WEBHOOK_SECRET))
    }

    @Test
    fun `forged, altered, old or malformed deliveries are refused`() {
        val header = KemyPayWebhook.signatureHeaderFor(body, WEBHOOK_SECRET, timestamp = 1_766_401_200)
        val now = 1_766_401_200L
        assertFailsWith<WebhookSignatureException> { KemyPayWebhook.verify(body, header, "whsec_fake_other", now = now) }
        assertFailsWith<WebhookSignatureException> { KemyPayWebhook.verify(body + ' '.code.toByte(), header, WEBHOOK_SECRET, now = now) }
        assertFailsWith<WebhookSignatureException> { KemyPayWebhook.verify(body, header, WEBHOOK_SECRET, now = now + 301) }
        assertFailsWith<WebhookSignatureException> { KemyPayWebhook.verify(body, header, WEBHOOK_SECRET, now = now - 301) }
        assertFailsWith<WebhookSignatureException> { KemyPayWebhook.verify(body, null, WEBHOOK_SECRET, now = now) }
        assertFailsWith<WebhookSignatureException> { KemyPayWebhook.verify(body, "t=abc,v1=xyz", WEBHOOK_SECRET, now = now) }
    }

    @Test
    fun `several v1 signatures are accepted during a secret rotation`() {
        val good = KemyPayWebhook.computeSignature(1_766_401_200, body, WEBHOOK_SECRET)
        val header = "t=1766401200,v1=${"0".repeat(64)},v1=$good"
        assertEquals("evt_1", KemyPayWebhook.verify(body, header, WEBHOOK_SECRET, now = 1_766_401_200).id)
    }
}

class ShopTest {
    @Test
    fun `the price comes from the server and only the client secret goes to the app`() {
        val api = FakeKemyPay()
        val checkout = Shop(api, log = {}).createCheckout("USD")
        val (call, body) = api.calls.single()
        assertEquals("POST /payment-sessions", call)
        assertEquals("\"9.00\"", body!!["amount"].toString(), "the amount is a string")
        assertEquals(setOf("order", "client_secret", "url", "expires_at"), checkout.keys)
        assertFailsWith<IllegalArgumentException> { Shop(api, log = {}).createCheckout("GBP") }
    }

    @Test
    fun `a webhook delivered twice ships the order once`() {
        val logs = mutableListOf<String>()
        val shop = Shop(FakeKemyPay(), log = { logs += it })
        val reference = (shop.createCheckout("USD")["order"] as JsonPrimitive).content
        val event = KemyPayEvent("evt_1", "payment_session.completed", "test", buildJsonObject { put("reference", reference) })
        shop.handleEvent(event)
        shop.handleEvent(event)
        assertEquals("paid", shop.orders[reference]!!.status)
        assertEquals(1, logs.count { "Ship it" in it })
    }

    @Test
    fun `the order status falls back on the API`() {
        val api = FakeKemyPay()
        val shop = Shop(api, log = {})
        val reference = (shop.createCheckout("XAF")["order"] as JsonPrimitive).content
        assertEquals("pending", (shop.orderStatus(reference)!!["status"] as JsonPrimitive).content)
        api.sessionStatus = "completed"
        assertEquals("paid", (shop.orderStatus(reference)!!["status"] as JsonPrimitive).content)
        assertEquals(null, shop.orderStatus("order-unknown"))
    }
}

/** The real routes on 127.0.0.1, with the fake KemyPay API. */
class RoutesTest {
    private fun post(port: Int, path: String, body: ByteArray, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
        connection.outputStream.use { it.write(body) }
        val status = connection.responseCode
        val text = (if (status >= 400) connection.errorStream else connection.inputStream).use { it.readBytes().toString(Charsets.UTF_8) }
        return status to text
    }

    @Test
    fun `checkout, signed webhook delivered twice, forged webhook refused`() {
        val logs = mutableListOf<String>()
        val shop = Shop(FakeKemyPay(), log = { logs += it })
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { route(it, shop, WEBHOOK_SECRET) }
        server.start()
        try {
            val port = server.address.port
            val (status, text) = post(port, "/api/checkout", """{"currency":"USD"}""".toByteArray())
            assertEquals(200, status)
            val checkout = Json.parseToJsonElement(text) as JsonObject
            assertFalse("sk_" in text)
            val reference = (checkout["order"] as JsonPrimitive).content

            val event = """{"id":"evt_9","type":"payment_session.completed","mode":"test","data":{"reference":"$reference","payment":{"method":"crypto","crypto_status":"paid"}}}""".toByteArray()
            val header = KemyPayWebhook.signatureHeaderFor(event, WEBHOOK_SECRET)
            repeat(2) { assertEquals(200, post(port, "/webhooks/kemypay", event, mapOf("X-KemyPay-Signature" to header)).first) }
            assertEquals(400, post(port, "/webhooks/kemypay", event, mapOf("X-KemyPay-Signature" to "t=1,v1=00")).first)

            assertEquals("paid", shop.orders[reference]!!.status)
            assertEquals(1, logs.count { "Ship it" in it })
            assertTrue(logs.any { "payment_session.completed" in it })
        } finally {
            server.stop(0)
        }
    }
}
