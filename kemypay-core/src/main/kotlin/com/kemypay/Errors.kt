package com.kemypay

/**
 * Stable error codes of [KemyPayException.code].
 *
 * The first group comes from the KemyPay API (public payment session endpoints); the second group is raised by the SDK
 * itself, before or without an API answer (`status` 0). The API may add codes later: always keep an `else` branch
 * when you switch on a code.
 */
public object KemyPayErrorCode {
    // ── API codes ──

    /** No key was sent. */
    public const val AUTHENTICATION_REQUIRED: String = "AUTHENTICATION_REQUIRED"

    /** Unknown or revoked key. */
    public const val AUTHENTICATION_FAILED: String = "AUTHENTICATION_FAILED"

    /** A secret key reached a public endpoint. */
    public const val PUBLISHABLE_KEY_REQUIRED: String = "PUBLISHABLE_KEY_REQUIRED"

    /** A publishable key was used on a server endpoint. */
    public const val PUBLISHABLE_KEY_NOT_ALLOWED: String = "PUBLISHABLE_KEY_NOT_ALLOWED"

    /** A secret key (`sk_…`) was given to a client-side SDK. */
    public const val SECRET_KEY_IN_BROWSER: String = "SECRET_KEY_IN_BROWSER"

    /**
     * Unknown session, wrong or altered `client_secret`, or a session of another account or mode. Also raised by the
     * SDK (status 0) when the string is not a `client_secret` at all.
     */
    public const val INVALID_CLIENT_SECRET: String = "INVALID_CLIENT_SECRET"

    /** Live publishable key with no allowed domain yet. */
    public const val NO_ALLOWED_DOMAIN: String = "NO_ALLOWED_DOMAIN"

    /** The page's domain is not an allowed domain of the key (web only). */
    public const val ORIGIN_NOT_ALLOWED: String = "ORIGIN_NOT_ALLOWED"

    /** The account is restricted. */
    public const val ACCOUNT_RESTRICTED: String = "ACCOUNT_RESTRICTED"

    /** The session can no longer be paid, or does not offer this method. See `details["status"]` and `details["reason"]`. */
    public const val PAYMENT_SESSION_CLOSED: String = "PAYMENT_SESSION_CLOSED"

    /**
     * Invalid fields ([KemyPayException.fieldErrors]). With status 409 and `details["status"] == "in_progress"`: a
     * mobile money request already waits on a phone.
     */
    public const val VALIDATION_ERROR: String = "VALIDATION_ERROR"

    /** Too many calls; wait [KemyPayException.retryAfter] seconds. */
    public const val RATE_LIMIT_EXCEEDED: String = "RATE_LIMIT_EXCEEDED"

    /** Live crypto payments are not open for this business yet (test mode works). */
    public const val CRYPTO_NOT_ENABLED: String = "CRYPTO_NOT_ENABLED"

    /** A live crypto payment was asked outside the production API. */
    public const val LIVE_CRYPTO_PRODUCTION_ONLY: String = "LIVE_CRYPTO_PRODUCTION_ONLY"

    /** The crypto payment could not be created; try again. */
    public const val CRYPTO_PAYMENT_FAILED: String = "CRYPTO_PAYMENT_FAILED"

    /** Unexpected error on the KemyPay side. */
    public const val INTERNAL_ERROR: String = "INTERNAL_ERROR"

    // ── Raised by the SDK ──

    /** Empty or unknown publishable key format. */
    public const val INVALID_PUBLISHABLE_KEY: String = "INVALID_PUBLISHABLE_KEY"

    /** A required parameter is missing or invalid (or a URL is not a KemyPay hosted page of the session). */
    public const val INVALID_ARGUMENT: String = "INVALID_ARGUMENT"

    /** No answer from KemyPay (offline, DNS, TLS…). */
    public const val NETWORK_ERROR: String = "NETWORK_ERROR"

    /** No answer in time, or the session did not reach a final status in time ([KemyPay.pollSession]). */
    public const val TIMEOUT: String = "TIMEOUT"

    /** The URL launcher of your app could not open the hosted payment page. */
    public const val LAUNCH_FAILED: String = "LAUNCH_FAILED"

    /** Unexpected answer (not the KemyPay JSON envelope). */
    public const val API_ERROR: String = "API_ERROR"
}

/**
 * Base class of every error thrown by the KemyPay SDK. Catch it, or one of its subclasses:
 *
 * | Subclass | When |
 * |---|---|
 * | [AuthenticationException] | Key refused or invalid, `client_secret` invalid or unknown (HTTP 401, or before any call) |
 * | [PermissionException] | Account restricted, live crypto not enabled, no allowed domain (HTTP 403) |
 * | [InvalidRequestException] | Invalid parameters (`fieldErrors`), wrong state (HTTP 400, 404, 409, 422) |
 * | [PaymentSessionClosedException] | The session can no longer be paid with this method (an [InvalidRequestException]) |
 * | [RateLimitException] | Too many calls; wait [retryAfter] seconds (HTTP 429) |
 * | [ApiConnectionException] | No answer: offline, DNS, TLS, timeout (`NETWORK_ERROR`, `TIMEOUT`) |
 * | [ApiException] | Error on the KemyPay side or unexpected answer (HTTP 5xx, `API_ERROR`) |
 * | [LaunchFailedException] | Your URL launcher could not open the hosted page |
 *
 * Branch on [code] (stable), never on [message] (English, for developers, may change). Quote [requestId] when you
 * contact hi@kemypay.com. No key and no `client_secret` ever appear in an exception.
 *
 * Cancelling the coroutine of a call is not an error of the SDK: you get the usual `CancellationException`.
 */
public open class KemyPayException(
    /** Stable code: one of [KemyPayErrorCode], or a code the API added later. */
    public val code: String,
    /** Explanation in English, for you (not for the customer). */
    message: String,
    /** HTTP status of the API answer; 0 when no answer was received or the error was raised by the SDK. */
    public val status: Int = 0,
    /** Request id of the call (same as the `X-Request-ID` header of the answer). Quote it when you contact support. */
    public val requestId: String? = null,
    /** Extra data sent by the API: invalid fields, `retry_after`, `reason`, `status`… */
    public val details: Map<String, Any?>? = null,
    cause: Throwable? = null,
) : Exception(message, cause) {

    /** Explanation in English, for you (not for the customer). */
    override val message: String
        get() = super.message ?: code

    /** Seconds to wait before retrying, for [KemyPayErrorCode.RATE_LIMIT_EXCEEDED]; null otherwise. */
    public val retryAfter: Long?
        get() = when (val value = details?.get("retry_after")) {
            is Number -> value.toDouble().takeIf { it.isFinite() && it >= 0 }?.let { kotlin.math.ceil(it).toLong() }
            is String -> value.trim().toLongOrNull()
            else -> null
        }

    /** Field errors of a [KemyPayErrorCode.VALIDATION_ERROR] (field name → message); empty for other codes. */
    public val fieldErrors: Map<String, String>
        get() {
            if (code != KemyPayErrorCode.VALIDATION_ERROR) return emptyMap()
            return details.orEmpty().mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()
        }

    /** True for problems that may go away by themselves (network, timeout, rate limit, 5xx). */
    public val isTemporary: Boolean
        get() = code == KemyPayErrorCode.NETWORK_ERROR ||
            code == KemyPayErrorCode.TIMEOUT ||
            code == KemyPayErrorCode.RATE_LIMIT_EXCEEDED ||
            status >= 500

    override fun toString(): String = buildString {
        append(this@KemyPayException::class.simpleName).append('(').append(code)
        if (status != 0) append(", HTTP ").append(status)
        append("): ").append(message)
        if (requestId != null) append(" [request id ").append(requestId).append(']')
    }

    public companion object {
        /**
         * Builds the right subclass for an error [code] and HTTP [status] (used by the SDK, and by your tests to
         * fake an error).
         */
        @JvmStatic
        @JvmOverloads
        public fun of(
            code: String,
            message: String,
            status: Int = 0,
            requestId: String? = null,
            details: Map<String, Any?>? = null,
            cause: Throwable? = null,
        ): KemyPayException = when {
            code == KemyPayErrorCode.NETWORK_ERROR || code == KemyPayErrorCode.TIMEOUT ->
                ApiConnectionException(code, message, status, requestId, details, cause)
            code == KemyPayErrorCode.LAUNCH_FAILED -> LaunchFailedException(message, cause)
            code == KemyPayErrorCode.RATE_LIMIT_EXCEEDED || status == 429 ->
                RateLimitException(code, message, status, requestId, details, cause)
            code == KemyPayErrorCode.PAYMENT_SESSION_CLOSED ->
                PaymentSessionClosedException(message, status, requestId, details, cause)
            code in AUTHENTICATION_CODES || status == 401 ->
                AuthenticationException(code, message, status, requestId, details, cause)
            status == 403 -> PermissionException(code, message, status, requestId, details, cause)
            code == KemyPayErrorCode.INVALID_ARGUMENT || status in 400..499 ->
                InvalidRequestException(code, message, status, requestId, details, cause)
            else -> ApiException(code, message, status, requestId, details, cause)
        }

        private val AUTHENTICATION_CODES = setOf(
            KemyPayErrorCode.AUTHENTICATION_REQUIRED,
            KemyPayErrorCode.AUTHENTICATION_FAILED,
            KemyPayErrorCode.PUBLISHABLE_KEY_REQUIRED,
            KemyPayErrorCode.PUBLISHABLE_KEY_NOT_ALLOWED,
            KemyPayErrorCode.SECRET_KEY_IN_BROWSER,
            KemyPayErrorCode.INVALID_PUBLISHABLE_KEY,
            KemyPayErrorCode.INVALID_CLIENT_SECRET,
        )
    }
}

/** Key refused or invalid (`sk_…` given to the app, unknown key), or invalid `client_secret` (HTTP 401 or status 0). */
public class AuthenticationException(
    code: String,
    message: String,
    status: Int = 0,
    requestId: String? = null,
    details: Map<String, Any?>? = null,
    cause: Throwable? = null,
) : KemyPayException(code, message, status, requestId, details, cause)

/** The account may not do this (yet): restricted account, live crypto not enabled, no allowed domain (HTTP 403). */
public class PermissionException(
    code: String,
    message: String,
    status: Int = 0,
    requestId: String? = null,
    details: Map<String, Any?>? = null,
    cause: Throwable? = null,
) : KemyPayException(code, message, status, requestId, details, cause)

/** Invalid parameters or a request that does not fit the current state (HTTP 400, 404, 409, 422, or status 0). */
public open class InvalidRequestException(
    code: String,
    message: String,
    status: Int = 0,
    requestId: String? = null,
    details: Map<String, Any?>? = null,
    cause: Throwable? = null,
) : KemyPayException(code, message, status, requestId, details, cause)

/**
 * The session can no longer be paid (paid, expired, cancelled), does not offer this method, or the crypto cannot be
 * changed any more. `details["status"]` and `details["reason"]` say why. Create a new session on your server.
 */
public class PaymentSessionClosedException(
    message: String,
    status: Int = 0,
    requestId: String? = null,
    details: Map<String, Any?>? = null,
    cause: Throwable? = null,
) : InvalidRequestException(KemyPayErrorCode.PAYMENT_SESSION_CLOSED, message, status, requestId, details, cause)

/** Too many calls (HTTP 429): wait [retryAfter] seconds. [KemyPay.pollSession] does it for you. */
public class RateLimitException(
    code: String,
    message: String,
    status: Int = 0,
    requestId: String? = null,
    details: Map<String, Any?>? = null,
    cause: Throwable? = null,
) : KemyPayException(code, message, status, requestId, details, cause)

/** No answer from KemyPay: offline, DNS, TLS, or no answer in time (`NETWORK_ERROR`, `TIMEOUT`). */
public class ApiConnectionException(
    code: String,
    message: String,
    status: Int = 0,
    requestId: String? = null,
    details: Map<String, Any?>? = null,
    cause: Throwable? = null,
) : KemyPayException(code, message, status, requestId, details, cause)

/** Error on the KemyPay side (HTTP 5xx) or an answer that is not the KemyPay JSON envelope (`API_ERROR`). */
public class ApiException(
    code: String,
    message: String,
    status: Int = 0,
    requestId: String? = null,
    details: Map<String, Any?>? = null,
    cause: Throwable? = null,
) : KemyPayException(code, message, status, requestId, details, cause)

/** Your URL launcher could not open the hosted payment page (no browser, launcher returned false or threw). */
public class LaunchFailedException(
    message: String,
    cause: Throwable? = null,
) : KemyPayException(KemyPayErrorCode.LAUNCH_FAILED, message, 0, null, null, cause)
