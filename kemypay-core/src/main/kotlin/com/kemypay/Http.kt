package com.kemypay

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.security.SecureRandom
import kotlin.coroutines.coroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** One HTTP request sent by the SDK. */
public class KemyPayHttpRequest(
    /** `GET` or `POST`. */
    public val method: String,
    /** Full URL. */
    public val url: String,
    /** Headers to send (they include the `Authorization` and `X-Client-Secret` values: never log them). */
    public val headers: Map<String, String>,
    /** JSON body (UTF-8), or null. */
    public val body: ByteArray?,
    /** Timeout of this attempt. */
    public val timeout: Duration,
) {
    /** Without header values: they carry the key and the client secret. */
    override fun toString(): String = "KemyPayHttpRequest($method $url)"
}

/** The answer to a [KemyPayHttpRequest]. */
public class KemyPayHttpResponse(
    /** HTTP status. */
    public val status: Int,
    /** Headers; names are compared without case by [header]. */
    public val headers: Map<String, List<String>>,
    /** Raw body. */
    public val body: ByteArray,
) {
    /** First value of a header, the name compared without case. */
    public fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
}

/**
 * The HTTP transport of the SDK. The default one, [HttpUrlConnectionClient], has no dependency. Implement this
 * interface to use your own client (OkHttp with certificate pinning, a proxy, a fake in your tests):
 *
 * ```kotlin
 * class OkHttpKemyPayClient(private val ok: OkHttpClient) : KemyPayHttpClient {
 *     override suspend fun execute(request: KemyPayHttpRequest): KemyPayHttpResponse = withContext(Dispatchers.IO) {
 *         val body = request.body?.toRequestBody("application/json".toMediaType())
 *         val call = ok.newBuilder().callTimeout(request.timeout.toJavaDuration()).build().newCall(
 *             Request.Builder().url(request.url).method(request.method, body)
 *                 .headers(request.headers.toHeaders()).build(),
 *         )
 *         call.execute().use { KemyPayHttpResponse(it.code, it.headers.toMultimap(), it.body?.bytes() ?: ByteArray(0)) }
 *     }
 * }
 * ```
 *
 * Throw an [IOException] when no answer was received; the SDK turns it into a `NETWORK_ERROR`.
 * The SDK never retries a POST, whatever the client.
 */
public fun interface KemyPayHttpClient {
    /** Sends [request] and returns the answer, whatever its status. Must honour coroutine cancellation. */
    public suspend fun execute(request: KemyPayHttpRequest): KemyPayHttpResponse
}

/**
 * Default transport, on `java.net.HttpURLConnection` (part of Android and of every JVM): no dependency, no version
 * conflict with the OkHttp of your app. Redirects are not followed (the `Authorization` header never leaves the API
 * host). A cancelled coroutine closes the connection.
 */
public class HttpUrlConnectionClient : KemyPayHttpClient {
    override suspend fun execute(request: KemyPayHttpRequest): KemyPayHttpResponse = withContext(Dispatchers.IO) {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        val onCancel = coroutineContext.job.invokeOnCompletion { cause -> if (cause != null) connection.disconnect() }
        try {
            runInterruptible {
                val millis = request.timeout.inWholeMilliseconds.coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
                connection.requestMethod = request.method
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = millis
                connection.readTimeout = millis
                request.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                val body = request.body
                if (body != null) {
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(body.size)
                    connection.outputStream.use { it.write(body) }
                }
                val status = connection.responseCode
                val stream = if (status >= 400) connection.errorStream else connection.inputStream
                val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
                val headers = connection.headerFields.orEmpty().filterKeys { it != null }.mapKeys { it.key!! }
                KemyPayHttpResponse(status, headers, bytes)
            }
        } finally {
            onCancel.dispose()
        }
    }
}

// ── Internal layer: headers, retries, envelope ──

/** `X-KemyPay-Client` header: which SDK and version made the call (shown in your API logs). */
internal const val CLIENT_HEADER_VALUE: String = "kemypay-android/$KEMYPAY_VERSION"

/** `User-Agent` of the SDK (common contract of every KemyPay SDK). */
internal const val USER_AGENT_VALUE: String = "KemyPay-SDK/kotlin/$KEMYPAY_VERSION"

/** Statuses retried on idempotent (GET) calls. */
private val RETRYABLE_STATUSES = setOf(500, 502, 503, 504)

private val secureRandom = SecureRandom()

internal val json: Json = Json { ignoreUnknownKeys = true }

/** Random request id, sent in `X-Request-ID` (a new one per attempt) so every error carries an id. */
internal fun newRequestId(): String {
    val bytes = ByteArray(12).also { secureRandom.nextBytes(it) }
    return "req_" + bytes.joinToString("") { "%02x".format(it) }
}

internal class HttpSettings(
    val client: KemyPayHttpClient,
    val timeout: Duration,
    val maxRetries: Int,
    val retryBaseDelay: Duration,
    val maxRetryDelay: Duration,
)

/** `data` of a successful answer and the request id of the call. */
internal class ApiResult(val data: JsonObject?, val requestId: String)

/**
 * Sends one call and returns `data` of a successful envelope, or throws a [KemyPayException].
 *
 * Only GET calls are retried (network error, timeout, 5xx, 429 with a short `retry_after`), with a growing wait: a
 * POST may have reached KemyPay already, and a mobile money request must never ring the phone twice.
 */
internal suspend fun sendRequest(
    settings: HttpSettings,
    method: String,
    url: String,
    headers: Map<String, String>,
    body: JsonObject? = null,
): ApiResult {
    val retries = if (method == "GET") settings.maxRetries else 0
    var attempt = 0
    while (true) {
        try {
            return sendOnce(settings, method, url, headers, body)
        } catch (error: KemyPayException) {
            if (attempt >= retries) throw error
            val wait = retryDelay(settings, error, attempt) ?: throw error
            delay(wait)
            attempt++
        }
    }
}

private fun retryDelay(settings: HttpSettings, error: KemyPayException, attempt: Int): Duration? {
    if (error.code == KemyPayErrorCode.RATE_LIMIT_EXCEEDED) {
        val wait = (error.retryAfter ?: 1L).seconds
        return if (wait > settings.maxRetryDelay) null else wait
    }
    val retryable = error.code == KemyPayErrorCode.NETWORK_ERROR ||
        error.code == KemyPayErrorCode.TIMEOUT ||
        error.status in RETRYABLE_STATUSES
    if (!retryable) return null
    val grown = settings.retryBaseDelay * (1L shl attempt.coerceAtMost(20)).toInt()
    return if (grown > settings.maxRetryDelay) settings.maxRetryDelay else grown
}

private suspend fun sendOnce(
    settings: HttpSettings,
    method: String,
    url: String,
    headers: Map<String, String>,
    body: JsonObject?,
): ApiResult {
    val requestId = newRequestId()
    val allHeaders = LinkedHashMap<String, String>()
    allHeaders["Accept"] = "application/json"
    allHeaders["X-Request-ID"] = requestId
    allHeaders["X-KemyPay-Client"] = CLIENT_HEADER_VALUE
    allHeaders["User-Agent"] = USER_AGENT_VALUE
    allHeaders.putAll(headers)
    val bytes = body?.let {
        allHeaders["Content-Type"] = "application/json"
        it.toString().toByteArray(Charsets.UTF_8)
    }
    val request = KemyPayHttpRequest(method, url, allHeaders, bytes, settings.timeout)

    val response = try {
        withTimeoutOrNull(settings.timeout) { settings.client.execute(request) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (cause: SocketTimeoutException) {
        throw timeoutError(settings, requestId, cause)
    } catch (cause: KemyPayException) {
        throw cause
    } catch (cause: Exception) {
        throw KemyPayException.of(
            code = KemyPayErrorCode.NETWORK_ERROR,
            message = "Could not reach KemyPay. Check the connection and try again.",
            requestId = requestId,
            cause = cause,
        )
    } ?: throw timeoutError(settings, requestId, null)

    return readEnvelope(response, requestId)
}

private fun timeoutError(settings: HttpSettings, requestId: String, cause: Throwable?): KemyPayException =
    KemyPayException.of(
        code = KemyPayErrorCode.TIMEOUT,
        message = "No answer from KemyPay after ${settings.timeout.inWholeMilliseconds} ms.",
        requestId = requestId,
        cause = cause,
    )

private fun readEnvelope(response: KemyPayHttpResponse, requestId: String): ApiResult {
    val envelope = try {
        json.parseToJsonElement(response.body.toString(Charsets.UTF_8)) as? JsonObject
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    // Same value in the body and the X-Request-ID header of every API answer; ours if the API could not answer.
    val metaId = ((envelope?.get("meta") as? JsonObject)?.get("request_id") as? JsonPrimitive)
        ?.takeIf { it.isString && it.content.isNotEmpty() }?.content
    val id = metaId ?: response.header("X-Request-ID") ?: requestId

    val ok = response.status in 200..299
    val success = (envelope?.get("success") as? JsonPrimitive)?.content
    if (ok && envelope != null && success != "false" && envelope.containsKey("data")) {
        return ApiResult(envelope["data"] as? JsonObject, id)
    }

    val error = envelope?.get("error") as? JsonObject
    val code = (error?.get("code") as? JsonPrimitive)?.takeIf { it.isString }?.content
    if (error != null && code != null) {
        val message = (error["message"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "The request was refused."
        @Suppress("UNCHECKED_CAST")
        val details = (error["details"] as? JsonObject)?.toPlain() as Map<String, Any?>?
        throw KemyPayException.of(code, message, response.status, id, details)
    }
    throw KemyPayException.of(
        code = KemyPayErrorCode.API_ERROR,
        message = "Unexpected answer from KemyPay (HTTP ${response.status}).",
        status = response.status,
        requestId = id,
    )
}

/** Parses `data` with [parse]; any unexpected shape becomes an `API_ERROR`. */
internal fun <T> parseData(result: ApiResult, parse: (JsonObject) -> T): T {
    val data = result.data ?: throw unexpected(result, "`data` is not an object.", null)
    return try {
        parse(data)
    } catch (cause: ModelFormatException) {
        throw unexpected(result, cause.message ?: "unexpected shape.", cause)
    } catch (cause: IllegalArgumentException) {
        throw unexpected(result, cause.message ?: "unexpected shape.", cause)
    }
}

private fun unexpected(result: ApiResult, detail: String, cause: Throwable?): KemyPayException = KemyPayException.of(
    code = KemyPayErrorCode.API_ERROR,
    message = "Unexpected answer from KemyPay: $detail",
    requestId = result.requestId,
    cause = cause,
)

internal val DEFAULT_RETRY_BASE_DELAY: Duration = 500.milliseconds
