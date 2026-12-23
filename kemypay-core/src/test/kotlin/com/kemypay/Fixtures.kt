package com.kemypay

import kotlinx.coroutines.awaitCancellation
import java.io.IOException

const val SESSION_ID = "5f0c3a2e-8b1d-4c6e-9a7f-2d3b4c5e6f70"
const val CLIENT_SECRET = "${SESSION_ID}_secret_1766401200_AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_abcde"
const val PK_TEST = "pk_test_fake_4f8a2c1e9b7d"
const val PK_LIVE = "pk_live_fake_4f8a2c1e9b7d"
const val HOSTED_URL = "https://kemypay.com/pay/session/$SESSION_ID?t=tok_fake_123"

/** A fake HTTP client: answers from a queue, records every request. No network. */
class FakeHttpClient : KemyPayHttpClient {
    val requests = mutableListOf<KemyPayHttpRequest>()
    private val answers = ArrayDeque<suspend (KemyPayHttpRequest) -> KemyPayHttpResponse>()

    fun reply(status: Int, body: String, headers: Map<String, List<String>> = emptyMap()) = apply {
        answers.addLast { KemyPayHttpResponse(status, headers, body.toByteArray()) }
    }

    fun ok(data: String) = reply(200, """{"success":true,"data":$data,"meta":{"request_id":"req_api_ok"}}""")

    fun error(status: Int, code: String, message: String = "Refused.", details: String? = null) = reply(
        status,
        """{"success":false,"error":{"code":"$code","message":"$message"${details?.let { ",\"details\":$it" } ?: ""}},""" +
            """"meta":{"request_id":"req_api_err"}}""",
    )

    fun networkError() = apply { answers.addLast { throw IOException("Connection reset") } }

    fun hang() = apply { answers.addLast { awaitCancellation() } }

    override suspend fun execute(request: KemyPayHttpRequest): KemyPayHttpResponse {
        requests += request
        val answer = answers.removeFirstOrNull() ?: error("No fake answer left for ${request.method} ${request.url}")
        return answer(request)
    }

    fun body(index: Int): String = requests[index].body!!.toString(Charsets.UTF_8)
}

fun client(
    http: FakeHttpClient,
    key: String = PK_TEST,
    options: KemyPayOptions = KemyPayOptions(),
): KemyPay = KemyPay(key, options.copy(httpClient = http))

fun sessionJson(
    status: String = "open",
    paymentStatus: String = "none",
    method: String? = null,
    cryptoStatus: String? = null,
    failureReason: String? = null,
    url: String? = HOSTED_URL,
    amount: String = "\"9.00\"",
    currency: String = "USD",
): String {
    val crypto = cryptoStatus?.let {
        """{"status":"$it","currency":"USDT","network":"TRON","is_final":${it == "paid"}}"""
    } ?: "null"
    return """
    {
      "id": "$SESSION_ID",
      "status": "$status",
      "amount": $amount,
      "currency": "$currency",
      "description": "Premium T-shirt",
      "merchant": {"name": "Acme Shop", "logo_url": null},
      "methods": ["crypto", "mobile_money"],
      "expires_at": "2026-12-23T12:15:00+00:00",
      "mode": "test",
      "url": ${url?.let { "\"$it\"" } ?: "null"},
      "payment": {
        "method": ${method?.let { "\"$it\"" } ?: "null"},
        "status": "$paymentStatus",
        "failure_reason": ${failureReason?.let { "\"$it\"" } ?: "null"},
        "crypto": $crypto
      },
      "mobile_money": {
        "countries": [
          {"code": "CMR", "name": "Cameroon", "dial_code": "237",
           "operators": [{"code": "MTN_CMR", "name": "MTN", "total": "5100"}, {"code": "ORANGE_CMR", "name": "Orange", "total": null}]}
        ]
      }
    }
    """.trimIndent()
}

const val CRYPTO_PAYMENT_JSON = """
{
  "payment_id": "0b7e9a52-3f1c-4d8e-a6b2-9c0d1e2f3a4b",
  "pair": "USDT:TRON",
  "address": "TXfakeAddressForTests000000000000",
  "memo": null,
  "currency": "USDT",
  "network": "TRON",
  "amount": "10.000000",
  "amount_received": "0",
  "amount_remaining": "10.000000",
  "network_fee": "1.000000",
  "status": "created",
  "is_final": false,
  "expires_at": "2026-12-23T12:30:00Z",
  "pay_uri": "tron:TXfakeAddressForTests000000000000?amount=10",
  "qr": "data:image/svg+xml;base64,PHN2Zy8+"
}
"""

const val CRYPTO_OPTIONS_JSON = """
{
  "amount_usd": "9.00",
  "networks": [
    {"network": "TRON", "name": "Tron", "cryptos": [{"currency": "USDT", "name": "Tether USD (TRC-20)", "network_fee": "1.000000"}]},
    {"network": "BASE", "name": "Base", "cryptos": [
      {"currency": "USDC", "name": "USD Coin", "network_fee": "1.000000"},
      {"currency": "ETH", "name": "Ether", "network_fee": "0.000300"}
    ]}
  ],
  "payment": null
}
"""
