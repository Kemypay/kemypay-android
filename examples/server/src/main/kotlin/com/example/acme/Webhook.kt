package com.example.acme

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/** A verified KemyPay event. */
class KemyPayEvent(val id: String, val type: String, val mode: String?, val data: JsonObject)

/** The delivery is not a genuine, fresh KemyPay webhook: answer 400. */
class WebhookSignatureException(message: String) : Exception(message)

/**
 * Verification of KemyPay webhooks, ON YOUR SERVER ONLY (the whsec_… secret never goes into the app).
 *
 * Every delivery carries `X-KemyPay-Signature: t=<unix timestamp>,v1=<hex>`, where
 * `v1 = HMAC-SHA256(key: your endpoint secret, message: "<timestamp>.<raw body>")`. The signature is checked on the RAW
 * body, in constant time, and deliveries more than 5 minutes old (or ahead) are refused.
 */
object KemyPayWebhook {
    const val SIGNATURE_HEADER = "X-KemyPay-Signature"
    const val DEFAULT_TOLERANCE_SECONDS = 300L

    private val timestampPattern = Regex("^\\d{1,12}$")
    private val signaturePattern = Regex("^[0-9a-fA-F]{64}$")

    fun verify(
        payload: ByteArray,
        signatureHeader: String?,
        secret: String,
        toleranceSeconds: Long = DEFAULT_TOLERANCE_SECONDS,
        now: Long = System.currentTimeMillis() / 1000,
    ): KemyPayEvent {
        require(secret.isNotBlank()) { "Pass the signing secret of your webhook endpoint (Developers → Webhooks)." }
        require(toleranceSeconds >= 0) { "The tolerance must be 0 or more seconds." }

        var timestamp: Long? = null
        val signatures = mutableListOf<String>()
        for (item in (signatureHeader ?: "").split(',')) {
            val pair = item.trim().split('=', limit = 2)
            if (pair.size != 2) continue
            val (key, value) = pair
            if (key == "t" && timestampPattern.matches(value)) timestamp = value.toLong()
            if (key == "v1" && signaturePattern.matches(value)) signatures += value.lowercase()
        }
        if (timestamp == null || signatures.isEmpty()) {
            throw WebhookSignatureException(
                "Missing or malformed X-KemyPay-Signature header (expected \"t=<timestamp>,v1=<signature>\").",
            )
        }
        if (abs(now - timestamp) > toleranceSeconds) {
            throw WebhookSignatureException(
                "Timestamp outside the tolerance of $toleranceSeconds seconds: replayed or delayed delivery.",
            )
        }
        val expected = computeSignature(timestamp, payload, secret).toByteArray()
        // Constant-time comparison, for every v1 (several during a secret rotation).
        if (signatures.none { MessageDigest.isEqual(expected, it.toByteArray()) }) {
            throw WebhookSignatureException(
                "Signature mismatch: check the secret of the endpoint, and verify the raw body exactly as received.",
            )
        }

        val json = try {
            Json.parseToJsonElement(payload.toString(Charsets.UTF_8)) as? JsonObject
        } catch (_: Exception) {
            null
        }
        val id = (json?.get("id") as? JsonPrimitive)?.takeIf { it.isString }?.content
        val type = (json?.get("type") as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (json == null || id == null || type == null) {
            throw WebhookSignatureException("The webhook body is not a KemyPay event (no \"id\" or \"type\").")
        }
        return KemyPayEvent(
            id = id,
            type = type,
            mode = (json["mode"] as? JsonPrimitive)?.content,
            data = json["data"] as? JsonObject ?: JsonObject(emptyMap()),
        )
    }

    /** The v1 signature KemyPay computes for this timestamp and raw body. */
    fun computeSignature(timestamp: Long, payload: ByteArray, secret: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        mac.update("$timestamp.".toByteArray(Charsets.UTF_8))
        return mac.doFinal(payload).joinToString("") { "%02x".format(it) }
    }

    /** Builds a signature header, for your own tests (never needed in production). */
    fun signatureHeaderFor(payload: ByteArray, secret: String, timestamp: Long = System.currentTimeMillis() / 1000): String =
        "t=$timestamp,v1=${computeSignature(timestamp, payload, secret)}"
}
