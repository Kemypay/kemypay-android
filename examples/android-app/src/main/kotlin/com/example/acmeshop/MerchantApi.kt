package com.example.acmeshop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** What your server returns when it creates a checkout. Never the secret key. */
data class Checkout(
    /** Your order reference. */
    val order: String,
    /** The payment session's client_secret: opens this one session for 15 minutes. */
    val clientSecret: String,
    /** The session's hosted payment page (optional). */
    val url: String?,
)

/**
 * Talks to YOUR server (examples/server), never to KemyPay with a secret key.
 *
 *   POST /api/checkout          {"currency": "USD"}  →  {"order", "client_secret", "url", "expires_at"}
 *   GET  /api/orders/{order}                         →  {"order", "status": "pending" | "paid" | …, "paid_at"}
 */
class MerchantApi(private val baseUrl: String) {

    /** Asks your server for a payment session. The price is set by the server, never by the app. */
    suspend fun createCheckout(currency: String): Checkout {
        val json = request("POST", "/api/checkout", JSONObject().put("currency", currency).toString())
        return Checkout(
            order = json.getString("order"),
            clientSecret = json.getString("client_secret"),
            url = json.optString("url").takeIf { it.isNotEmpty() },
        )
    }

    /** Order status, as confirmed by your server (webhook or API), never by the app alone. */
    suspend fun orderStatus(order: String): String =
        request("GET", "/api/orders/" + URLEncoder.encode(order, "UTF-8"), null).getString("status")

    private suspend fun request(method: String, path: String, body: String?): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = connection.responseCode
            val text = (if (status >= 400) connection.errorStream else connection.inputStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (status >= 400 || json == null) {
                throw MerchantApiException(json?.optString("error")?.takeIf { it.isNotEmpty() } ?: "Your server answered HTTP $status.")
            }
            json
        } finally {
            connection.disconnect()
        }
    }
}

class MerchantApiException(message: String) : Exception(message)
