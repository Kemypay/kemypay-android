package com.example.acme

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** Calls the KemyPay API with the SECRET key and returns `data` (see [KemyPayServerApi]). */
fun interface KemyPayApi {
    fun call(method: String, path: String, body: JsonObject?): JsonObject
}

class Order(val reference: String, val sessionId: String) {
    @Volatile var status: String = "pending"
    @Volatile var paidAt: String? = null
}

/**
 * The shop: one product, the PRICE IS SET HERE, ON THE SERVER. The app only picks the currency, never the amount.
 * Amounts are always strings, in the unit of the currency.
 */
class Shop(private val kemypay: KemyPayApi, private val log: (String) -> Unit = ::println) {
    val product = "Premium T-shirt"

    /** USD first: crypto is paid from anywhere. The second currency also offers mobile money in its country. */
    val prices = linkedMapOf("USD" to "9.00", "EUR" to "8.50", "XAF" to "5000")

    // In-memory "database". Use your real database in production.
    val orders = ConcurrentHashMap<String, Order>()
    private val processedEvents = ConcurrentHashMap.newKeySet<String>() // a webhook can be delivered more than once

    /** Creates a payment session and returns only what the app needs: never the secret key. */
    fun createCheckout(currency: String): JsonObject {
        val amount = prices[currency]
            ?: throw IllegalArgumentException("Unknown currency. Use one of: ${prices.keys.joinToString()}.")
        val reference = "order-${System.currentTimeMillis()}"
        // `reference` makes the call idempotent: a network retry with the same body returns the same session.
        // No `methods`: the session offers crypto AND mobile money (the default). Send ["crypto"] for crypto only.
        val session = kemypay.call(
            "POST",
            "/payment-sessions",
            buildJsonObject {
                put("amount", amount)
                put("currency", currency)
                put("description", product)
                put("reference", reference)
                putJsonObject("metadata") { put("product", product) }
            },
        )
        orders[reference] = Order(reference, session.string("id"))
        return buildJsonObject {
            put("order", reference)
            put("client_secret", session.string("client_secret"))
            put("url", session.string("url"))
            put("expires_at", session.string("expires_at"))
        }
    }

    /** Order status, confirmed by the webhook, or by reading the session with the secret key (safety net). */
    fun orderStatus(reference: String): JsonObject? {
        val order = orders[reference] ?: return null
        if (order.status == "pending") {
            val session = kemypay.call("GET", "/payment-sessions/${order.sessionId}", null)
            when (session.string("status")) {
                "completed" -> fulfil(reference, "api")
                "expired", "cancelled" -> order.status = session.string("status")
            }
        }
        return buildJsonObject {
            put("order", reference)
            put("status", order.status)
            put("paid_at", order.paidAt)
        }
    }

    /** Handles a VERIFIED event, once. */
    fun handleEvent(event: KemyPayEvent) {
        if (!processedEvents.add(event.id)) return // duplicate delivery: already handled
        val reference = (event.data["reference"] as? JsonPrimitive)?.content
        log("Webhook ${event.type} (${event.mode}) for ${reference ?: "unknown order"}")
        when (event.type) {
            "payment_session.completed" -> {
                // Crypto: "paid" / "paid_over" = the full amount arrived. "wrong_amount" (less) and "paid_late" also
                // complete the session (the money is on your balance): decide yourself; here we only flag it.
                val payment = event.data["payment"] as? JsonObject
                val method = (payment?.get("method") as? JsonPrimitive)?.content
                val cryptoStatus = (payment?.get("crypto_status") as? JsonPrimitive)?.content
                if (method == "crypto" && cryptoStatus !in setOf("paid", "paid_over")) {
                    log("Order $reference: crypto $cryptoStatus. Check the amount before shipping.")
                }
                if (reference != null) fulfil(reference, "webhook")
            }
            "payment_session.expired", "payment_session.cancelled" -> {
                val order = orders[reference]
                if (order != null && order.status == "pending") order.status = event.type.substringAfter('.')
            }
            // payment_session.payment_failed: the session stays open, the customer can retry.
        }
    }

    /** Ships the order, never twice. */
    @Synchronized
    fun fulfil(reference: String, source: String) {
        val order = orders[reference] ?: return
        if (order.status == "paid") return
        order.status = "paid"
        order.paidAt = Instant.now().toString()
        log("Order $reference paid (confirmed by $source). Ship it!")
    }
}

private fun JsonObject.string(field: String): String =
    (this[field] as? JsonPrimitive)?.content ?: error("KemyPay answer without `$field`.")
