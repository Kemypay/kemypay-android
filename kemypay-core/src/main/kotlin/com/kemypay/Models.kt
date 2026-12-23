// Typed, immutable models of the public payment session endpoints (see openapi.yaml: PublicPaymentSession,
// SessionPaymentState, SessionCryptoOptions, SessionCryptoPayment).
//
// Amounts are ALWAYS decimal strings ("9.00", "9.100000"), never Double: use java.math.BigDecimal if you need to compute.
package com.kemypay

import java.time.Instant

/** Mode of a key, a session and a payment. */
public enum class KemyPayMode(
    /** Value sent by the API. */
    public val value: String,
) {
    /** `pk_test_` key: no real money. */
    TEST("test"),

    /** `pk_live_` key: real money. */
    LIVE("live"),

    /** A value this version of the SDK does not know yet. */
    UNKNOWN("unknown"),
    ;

    public companion object {
        /** Reads an API value; [UNKNOWN] for anything else. */
        @JvmStatic
        public fun parse(value: String?): KemyPayMode = entries.firstOrNull { it.value == value } ?: UNKNOWN
    }
}

/** Status of a payment session. */
public enum class PaymentSessionStatus(
    /** Value sent by the API. */
    public val value: String,
) {
    /** Can be paid. */
    OPEN("open"),

    /** Paid. */
    COMPLETED("completed"),

    /** Not paid in time. */
    EXPIRED("expired"),

    /** Cancelled by the merchant. */
    CANCELLED("cancelled"),

    /** A value this version of the SDK does not know yet. */
    UNKNOWN("unknown"),
    ;

    public companion object {
        /** Reads an API value; [UNKNOWN] for anything else. */
        @JvmStatic
        public fun parse(value: String?): PaymentSessionStatus = entries.firstOrNull { it.value == value } ?: UNKNOWN
    }
}

/** Payment method of a session. */
public enum class PaymentMethod(
    /** Value sent by the API. */
    public val value: String,
) {
    /** Crypto, worldwide. */
    CRYPTO("crypto"),

    /** Mobile money. */
    MOBILE_MONEY("mobile_money"),

    /** A value this version of the SDK does not know yet. */
    UNKNOWN("unknown"),
    ;

    public companion object {
        /** Reads an API value; [UNKNOWN] for anything else. */
        @JvmStatic
        public fun parse(value: String?): PaymentMethod = entries.firstOrNull { it.value == value } ?: UNKNOWN
    }
}

/** Status of the latest payment attempt of a session. */
public enum class PaymentAttemptStatus(
    /** Value sent by the API. */
    public val value: String,
) {
    /** Nothing started. */
    NONE("none"),

    /** Waiting for the customer or the network. */
    PENDING("pending"),

    /** Paid. */
    COMPLETED("completed"),

    /** The mobile money attempt failed; the customer can retry while the session is open. */
    FAILED("failed"),

    /** A value this version of the SDK does not know yet. */
    UNKNOWN("unknown"),
    ;

    public companion object {
        /** Reads an API value; [UNKNOWN] for anything else. */
        @JvmStatic
        public fun parse(value: String?): PaymentAttemptStatus = entries.firstOrNull { it.value == value } ?: UNKNOWN
    }
}

/** Status of a crypto payment. [CryptoPayment.isFinal] tells whether it can still change. */
public enum class CryptoPaymentStatus(
    /** Value sent by the API. */
    public val value: String,
) {
    /** Address shown, nothing received yet. */
    CREATED("created"),

    /** The network saw the transfer (not confirmed yet). */
    SEEN("seen"),

    /** Accepted by the network, being confirmed. */
    ACCEPTED("accepted"),

    /** Less than the amount arrived; the customer can still send the rest. */
    WRONG_AMOUNT_WAITING("wrong_amount_waiting"),

    /** The exact amount arrived. */
    PAID("paid"),

    /** More than the amount arrived. */
    PAID_OVER("paid_over"),

    /** Less than the amount arrived and the deadline passed. */
    WRONG_AMOUNT("wrong_amount"),

    /** The money arrived after the deadline. */
    PAID_LATE("paid_late"),

    /** Nothing arrived in time. */
    EXPIRED("expired"),

    /** Cancelled. */
    CANCELLED("cancelled"),

    /** Checked by our team. */
    UNDER_REVIEW("under_review"),

    /** A value this version of the SDK does not know yet. */
    UNKNOWN("unknown"),
    ;

    public companion object {
        /** Reads an API value; [UNKNOWN] for anything else. */
        @JvmStatic
        public fun parse(value: String?): CryptoPaymentStatus = entries.firstOrNull { it.value == value } ?: UNKNOWN
    }
}

/** The merchant shown to the customer. */
public data class Merchant(
    /** Name of the service or of the business. */
    val name: String,
    /** Logo, if any. */
    val logoUrl: String? = null,
)

/**
 * Live state of the open crypto payment of a session, shown as soon as the transfer is seen on the network, before the
 * session itself becomes [PaymentSessionStatus.COMPLETED].
 */
public data class SessionCryptoState(
    /** Status of the crypto payment. */
    val status: CryptoPaymentStatus,
    /** For example `USDT`. */
    val currency: String? = null,
    /** For example `TRON`. */
    val network: String? = null,
    /** True once the crypto payment cannot change any more. */
    val isFinal: Boolean = false,
)

/** Latest payment attempt of a session. */
public data class PaymentState(
    /** Status of the attempt. */
    val status: PaymentAttemptStatus,
    /** Method of the attempt, null when nothing started. */
    val method: PaymentMethod? = null,
    /** Mobile money: why the attempt failed, in plain English, ready to show. Null otherwise. */
    val failureReason: String? = null,
    /** Live state of the crypto payment while one is open; null for other methods. */
    val crypto: SessionCryptoState? = null,
)

/** A mobile money operator offered for a session. */
public data class MobileMoneyOperator(
    /** Stable operator code to send in [MobileMoneyPaymentParams.operator], for example `MTN_CMR`. */
    val code: String,
    /** For example `MTN`. */
    val name: String,
    /** What the customer pays with this operator (decimal string), when known. */
    val total: String? = null,
)

/** A mobile money country offered for a session. */
public data class MobileMoneyCountry(
    /** ISO 3166-1 alpha-3 code, for example `CMR`. */
    val code: String,
    /** In the language of [KemyPayOptions.locale], for example `Cameroon`. */
    val name: String,
    /** For example `237`. */
    val dialCode: String,
    /** Operators of this country. */
    val operators: List<MobileMoneyOperator>,
)

/**
 * A payment session as the app sees it.
 *
 * Your reference, metadata, customer email and return URLs are never returned to the app: read them on your server
 * with your secret key.
 */
public data class PaymentSession(
    /** Session id (UUID). */
    val id: String,
    /** `open`, `completed`, `expired` or `cancelled`. */
    val status: PaymentSessionStatus,
    /** Decimal string in the currency's unit, for example `"9.00"`. Never a number. */
    val amount: String,
    /** ISO 4217 code, for example `USD`. */
    val currency: String,
    /** Shown to the customer. */
    val description: String?,
    /** Your service or business, as shown to the customer. */
    val merchant: Merchant,
    /** Methods your server allowed for this session. */
    val methods: List<PaymentMethod>,
    /** After this instant the session can no longer be paid. */
    val expiresAt: Instant,
    /** `test` or `live`. */
    val mode: KemyPayMode,
    /** Hosted payment page of this session while it can be paid, null otherwise. See [KemyPay.openHostedPage]. */
    val url: String?,
    /** Latest payment attempt. */
    val payment: PaymentState,
    /** Countries and operators, present while the session can be paid by mobile money. */
    val mobileMoneyCountries: List<MobileMoneyCountry>?,
) {
    /** True if the session offers crypto. */
    val acceptsCrypto: Boolean get() = PaymentMethod.CRYPTO in methods

    /** True if the session offers mobile money. */
    val acceptsMobileMoney: Boolean get() = PaymentMethod.MOBILE_MONEY in methods

    /** True once the session will not change any more by itself (paid, expired or cancelled). */
    val isFinal: Boolean
        get() = status != PaymentSessionStatus.OPEN || payment.status == PaymentAttemptStatus.COMPLETED

    /** True once the session is paid. */
    val isPaid: Boolean
        get() = status == PaymentSessionStatus.COMPLETED || payment.status == PaymentAttemptStatus.COMPLETED
}

/** A crypto the customer can pay with, on one network. */
public data class CryptoOption(
    /** For example `USDT`. */
    val currency: String,
    /** For example `Tether USD (TRC-20)`. */
    val name: String,
    /** Network fee paid by the customer, as a decimal string in this crypto. */
    val networkFee: String,
)

/** A network and the cryptos open on it for a session. */
public data class CryptoNetwork(
    /** Network code to send in [CryptoPaymentParams.network], for example `TRON`. */
    val network: String,
    /** For example `Tron`. */
    val name: String,
    /** Cryptos open on this network. */
    val cryptos: List<CryptoOption>,
)

/** A crypto payment: where to send, how much, until when. */
public data class CryptoPayment(
    /** Crypto payment id (UUID). */
    val paymentId: String,
    /** `CURRENCY:NETWORK`, for example `USDT:TRON`. */
    val pair: String?,
    /** Address the customer sends the crypto to. */
    val address: String,
    /**
     * Required comment / memo on networks that need one (TON); null elsewhere. **Always show it when present**: a
     * transfer without it cannot be matched.
     */
    val memo: String?,
    /** For example `USDT`. */
    val currency: String,
    /** For example `TRON`. */
    val network: String,
    /** Exact amount to send, network fee included (decimal string). */
    val amount: String,
    /** Amount received so far (decimal string). */
    val amountReceived: String,
    /** Amount still to send (decimal string). */
    val amountRemaining: String,
    /** Network fee included in [amount] (decimal string). */
    val networkFee: String,
    /** Status of the crypto payment. */
    val status: CryptoPaymentStatus,
    /** True once the payment cannot change any more. */
    val isFinal: Boolean,
    /** Deadline of the crypto payment (30 minutes at most). */
    val expiresAt: Instant,
    /** Wallet link that pre-fills the transfer, when the network supports one. Open it with an `ACTION_VIEW` intent. */
    val payUri: String?,
    /**
     * QR code as an SVG data URI (`data:image/svg+xml;…`). On Android, it is usually simpler to draw your own QR code
     * from [payUri] (or [address]) — see the example app.
     */
    val qr: String,
)

/** Cryptos and networks available for a session, and the crypto payment already opened, if any. */
public data class CryptoOptions(
    /** Session amount in US dollars (decimal string), at the exchange rate of the day the session was created. */
    val amountUsd: String,
    /** Networks, each with its cryptos. */
    val networks: List<CryptoNetwork>,
    /** Crypto payment already opened for this session (app restarted, screen reopened), or null. */
    val payment: CryptoPayment?,
)

/** What [KemyPay.payWithCrypto] sends. */
public data class CryptoPaymentParams(
    /** For example `USDT`. */
    val currency: String,
    /** For example `TRON`. */
    val network: String,
)

/** What [KemyPay.payWithMobileMoney] sends. */
public data class MobileMoneyPaymentParams(
    /** ISO 3166-1 alpha-3 code, from [PaymentSession.mobileMoneyCountries], for example `CMR`. */
    val country: String,
    /** Operator code, from [MobileMoneyCountry.operators], for example `MTN_CMR`. */
    val operator: String,
    /** The customer's mobile money number, national format (`670000789`) or with the country code (`237670000789`). */
    val phone: String,
)
