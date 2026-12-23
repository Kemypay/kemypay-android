// Internal JSON readers. Any unexpected shape throws a ModelFormatException, turned into API_ERROR by the HTTP layer.
package com.kemypay

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

internal class ModelFormatException(message: String) : RuntimeException(message)

private val INTEGER = Regex("^-?\\d+$")

internal fun JsonElement?.asObject(field: String): JsonObject =
    this as? JsonObject ?: throw ModelFormatException("`$field` is not an object.")

internal fun JsonObject.list(field: String): JsonArray =
    this[field] as? JsonArray ?: throw ModelFormatException("`$field` is not a list.")

internal fun JsonObject.string(field: String): String {
    val value = this[field]
    if (value is JsonPrimitive && value.isString) return value.content
    throw ModelFormatException("`$field` is missing or not a string.")
}

internal fun JsonObject.optString(field: String): String? {
    val value = this[field] ?: return null
    if (value is JsonNull) return null
    if (value is JsonPrimitive && value.isString) return value.content
    throw ModelFormatException("`$field` is not a string.")
}

/**
 * Amounts are decimal strings. An integer is accepted (exact); a number with a fraction or an exponent never is, because
 * it may already have lost precision.
 */
internal fun JsonObject.amount(field: String): String {
    val value = this[field]
    if (value is JsonPrimitive && value !is JsonNull) {
        if (value.isString) return value.content
        if (INTEGER.matches(value.content)) return value.content
    }
    throw ModelFormatException("`$field` is not a decimal string.")
}

internal fun JsonObject.optAmount(field: String): String? =
    if (this[field] == null || this[field] is JsonNull) null else amount(field)

internal fun JsonObject.bool(field: String): Boolean = (this[field] as? JsonPrimitive)?.booleanOrNull == true

internal fun JsonObject.instant(field: String): Instant {
    val value = string(field)
    return try {
        OffsetDateTime.parse(value).toInstant()
    } catch (_: DateTimeParseException) {
        try {
            Instant.parse(value)
        } catch (_: DateTimeParseException) {
            throw ModelFormatException("`$field` is not an ISO 8601 date.")
        }
    }
}

internal fun JsonObject.isNullOrAbsent(field: String): Boolean = this[field] == null || this[field] is JsonNull

/** A JSON value as plain Kotlin values (for [KemyPayException.details]): String, Long, BigDecimal, Boolean, Map, List. */
internal fun JsonElement.toPlain(): Any? = when (this) {
    is JsonNull -> null
    is JsonObject -> mapValues { it.value.toPlain() }
    is JsonArray -> map { it.toPlain() }
    is JsonPrimitive -> when {
        isString -> content
        content == "true" -> true
        content == "false" -> false
        else -> content.toLongOrNull() ?: content.toBigDecimalOrNull() ?: content
    }
}

private fun String.toBigDecimalOrNull(): BigDecimal? = try {
    BigDecimal(this)
} catch (_: NumberFormatException) {
    null
}

// ── Models ──

internal fun parseSession(json: JsonObject): PaymentSession = PaymentSession(
    id = json.string("id"),
    status = PaymentSessionStatus.parse(json.string("status")),
    amount = json.amount("amount"),
    currency = json.string("currency"),
    description = json.optString("description"),
    merchant = json["merchant"].asObject("merchant").let {
        Merchant(name = it.string("name"), logoUrl = it.optString("logo_url"))
    },
    methods = json.list("methods").map { PaymentMethod.parse((it as? JsonPrimitive)?.content) },
    expiresAt = json.instant("expires_at"),
    mode = KemyPayMode.parse(json.optString("mode")),
    url = json.optString("url"),
    payment = if (json.isNullOrAbsent("payment")) {
        PaymentState(status = PaymentAttemptStatus.NONE)
    } else {
        parsePaymentState(json["payment"].asObject("payment"))
    },
    mobileMoneyCountries = if (json.isNullOrAbsent("mobile_money")) {
        null
    } else {
        json["mobile_money"].asObject("mobile_money").list("countries").map { country ->
            val c = country.asObject("countries[]")
            MobileMoneyCountry(
                code = c.string("code"),
                name = c.string("name"),
                dialCode = c.string("dial_code"),
                operators = c.list("operators").map { operator ->
                    val o = operator.asObject("operators[]")
                    MobileMoneyOperator(code = o.string("code"), name = o.string("name"), total = o.optAmount("total"))
                },
            )
        }
    },
)

internal fun parsePaymentState(json: JsonObject): PaymentState = PaymentState(
    status = PaymentAttemptStatus.parse(json.optString("status")),
    method = json.optString("method")?.let { PaymentMethod.parse(it) },
    failureReason = json.optString("failure_reason"),
    crypto = if (json.isNullOrAbsent("crypto")) {
        null
    } else {
        json["crypto"].asObject("payment.crypto").let {
            SessionCryptoState(
                status = CryptoPaymentStatus.parse(it.optString("status")),
                currency = it.optString("currency"),
                network = it.optString("network"),
                isFinal = it.bool("is_final"),
            )
        }
    },
)

internal fun parseCryptoPayment(json: JsonObject): CryptoPayment = CryptoPayment(
    paymentId = json.string("payment_id"),
    pair = json.optString("pair"),
    address = json.string("address"),
    memo = json.optString("memo"),
    currency = json.string("currency"),
    network = json.string("network"),
    amount = json.amount("amount"),
    amountReceived = json.amount("amount_received"),
    amountRemaining = json.amount("amount_remaining"),
    networkFee = json.amount("network_fee"),
    status = CryptoPaymentStatus.parse(json.optString("status")),
    isFinal = json.bool("is_final"),
    expiresAt = json.instant("expires_at"),
    payUri = json.optString("pay_uri"),
    qr = json.string("qr"),
)

internal fun parseCryptoOptions(json: JsonObject): CryptoOptions = CryptoOptions(
    amountUsd = json.amount("amount_usd"),
    networks = json.list("networks").map { network ->
        val n = network.asObject("networks[]")
        CryptoNetwork(
            network = n.string("network"),
            name = n.string("name"),
            cryptos = n.list("cryptos").map { crypto ->
                val c = crypto.asObject("cryptos[]")
                CryptoOption(currency = c.string("currency"), name = c.string("name"), networkFee = c.amount("network_fee"))
            },
        )
    },
    payment = if (json.isNullOrAbsent("payment")) null else parseCryptoPayment(json["payment"].asObject("payment")),
)
