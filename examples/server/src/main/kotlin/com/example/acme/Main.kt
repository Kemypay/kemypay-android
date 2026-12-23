// The merchant server of the Acme Shop example app (JDK HTTP server, no framework). Run it on your machine:
//
//   export KEMYPAY_SECRET_KEY=sk_test_…      # your TEST secret key: server side only, never in the app
//   export KEMYPAY_WEBHOOK_SECRET=whsec_…    # the signing secret of your webhook endpoint
//   ./gradlew :examples:server:run
//
//   POST /api/checkout       creates a payment session with the SECRET key; returns only what the app needs
//   GET  /api/orders/{ref}   order status, confirmed by the webhook or by the API (never by the app)
//   POST /webhooks/kemypay   receives and verifies KemyPay webhooks
//
// The Android emulator reaches it at http://10.0.2.2:3000. Same contract as the kemypay.js checkout example.
package com.example.acme

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.net.URLDecoder
import kotlin.system.exitProcess

/** The KemyPay API with the secret key (plain HttpURLConnection; any HTTP client works). */
class KemyPayServerApi(private val apiBase: String, private val secretKey: String) : KemyPayApi {
    override fun call(method: String, path: String, body: JsonObject?): JsonObject {
        val connection = URL(apiBase.trimEnd('/') + path).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 30_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("Authorization", "Bearer $secretKey")
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "KemyPay-SDK/kotlin-example/1.0.0")
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val status = connection.responseCode
        val text = (if (status >= 400) connection.errorStream else connection.inputStream)
            ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        val json = Json.parseToJsonElement(text) as JsonObject
        if ((json["success"] as? JsonPrimitive)?.content != "true") {
            val error = json["error"] as? JsonObject
            val meta = json["meta"] as? JsonObject
            throw IllegalStateException("${error?.get("code")}: ${error?.get("message")} (request id ${meta?.get("request_id")})")
        }
        return json["data"] as JsonObject
    }
}

fun main() {
    val env = System.getenv()
    val port = env["PORT"]?.toIntOrNull() ?: 3000
    val apiBase = env["KEMYPAY_API_BASE"] ?: "https://api.kemypay.com/v1"
    val secretKey = env["KEMYPAY_SECRET_KEY"].orEmpty()
    val webhookSecret = env["KEMYPAY_WEBHOOK_SECRET"].orEmpty()

    if (!secretKey.startsWith("sk_test_")) {
        System.err.println("Set KEMYPAY_SECRET_KEY to your TEST secret key (sk_test_…). This example never uses live keys.")
        exitProcess(1)
    }
    if (webhookSecret.isEmpty()) System.err.println("KEMYPAY_WEBHOOK_SECRET is not set: webhooks will be refused.")

    val shop = Shop(KemyPayServerApi(apiBase, secretKey))
    val server = HttpServer.create(InetSocketAddress(port), 0)
    server.createContext("/") { exchange ->
        try {
            route(exchange, shop, webhookSecret)
        } catch (e: Exception) {
            System.err.println("Error: ${e.message}")
            send(exchange, 502, buildJsonObject { put("error", e.message ?: "error") })
        }
    }
    server.start()
    println("Merchant server on http://localhost:$port (test mode)")
}

fun route(exchange: HttpExchange, shop: Shop, webhookSecret: String) {
    val path = exchange.requestURI.path
    val method = exchange.requestMethod
    when {
        method == "POST" && path == "/api/checkout" -> {
            val raw = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val input = if (raw.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(raw) as JsonObject
            val currency = (input["currency"] as? JsonPrimitive)?.content ?: "USD"
            send(exchange, 200, shop.createCheckout(currency))
        }
        method == "GET" && path.startsWith("/api/orders/") -> {
            val reference = URLDecoder.decode(path.removePrefix("/api/orders/"), "UTF-8")
            val status = shop.orderStatus(reference)
            if (status == null) send(exchange, 404, buildJsonObject { put("error", "Unknown order") }) else send(exchange, 200, status)
        }
        method == "POST" && path == "/webhooks/kemypay" -> {
            // The RAW bytes: the signature is computed on the exact body.
            val raw = exchange.requestBody.readBytes()
            val event = try {
                KemyPayWebhook.verify(raw, exchange.requestHeaders.getFirst(KemyPayWebhook.SIGNATURE_HEADER), webhookSecret)
            } catch (e: Exception) {
                System.err.println("Webhook refused: ${e.message}")
                return send(exchange, 400, buildJsonObject { put("error", "Invalid signature") })
            }
            shop.handleEvent(event)
            send(exchange, 200, buildJsonObject { put("received", true) }) // answer 2xx fast, or KemyPay retries
        }
        else -> send(exchange, 404, buildJsonObject { put("error", "Not found") })
    }
}

fun send(exchange: HttpExchange, status: Int, body: JsonElement) {
    val bytes = body.toString().toByteArray()
    exchange.responseHeaders.add("Content-Type", "application/json")
    exchange.responseHeaders.add("Cache-Control", "no-store")
    exchange.sendResponseHeaders(status, bytes.size.toLong())
    exchange.responseBody.use { it.write(bytes) }
}
