package com.example.acmeshop

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kemypay.ApiConnectionException
import com.kemypay.CryptoOptions
import com.kemypay.CryptoPayment
import com.kemypay.CryptoPaymentParams
import com.kemypay.InvalidRequestException
import com.kemypay.KemyPay
import com.kemypay.KemyPayErrorCode
import com.kemypay.KemyPayException
import com.kemypay.KemyPayUrlLauncher
import com.kemypay.MobileMoneyPaymentParams
import com.kemypay.PaymentAttemptStatus
import com.kemypay.PaymentSession
import com.kemypay.PaymentSessionClosedException
import com.kemypay.PermissionException
import com.kemypay.android.KemyPayAndroid
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Step { SHOP, CHECKOUT, CRYPTO_PAYMENT, PAID }

data class CheckoutUiState(
    val step: Step = Step.SHOP,
    val busy: Boolean = false,
    val currency: String = "USD",
    val checkout: Checkout? = null,
    val session: PaymentSession? = null,
    val cryptoOptions: CryptoOptions? = null,
    val cryptoPayment: CryptoPayment? = null,
    /** Set while a mobile money request waits on the customer's phone. */
    val mobileMoneyPhone: String? = null,
    /** Order status confirmed by YOUR server (webhook), shown on the paid screen. */
    val orderStatus: String? = null,
    val error: String? = null,
    val fieldErrors: Map<String, String> = emptyMap(),
)

/**
 * The whole checkout. The SDK client is created once, with the publishable key (never a secret key) and the app
 * language; every call is a suspend function in viewModelScope, so leaving the screen cancels it.
 */
class CheckoutViewModel(application: Application) : AndroidViewModel(application) {

    private val kemypay: KemyPay = KemyPayAndroid.create(application, BuildConfig.KEMYPAY_PUBLISHABLE_KEY)
    private val merchant = MerchantApi(BuildConfig.ACME_SERVER_URL)
    private var pollJob: Job? = null

    private val _state = MutableStateFlow(CheckoutUiState())
    val state: StateFlow<CheckoutUiState> = _state.asStateFlow()

    fun selectCurrency(currency: String) = _state.update { it.copy(currency = currency) }

    /** 1. Your server creates the session; 2. the app reads it, crypto options first. */
    fun checkout() = launchAction {
        val checkout = merchant.createCheckout(_state.value.currency)
        val session = kemypay.retrieveSession(checkout.clientSecret)
        val options = if (session.acceptsCrypto) kemypay.getCryptoOptions(checkout.clientSecret) else null
        _state.update {
            it.copy(
                step = if (options?.payment != null) Step.CRYPTO_PAYMENT else Step.CHECKOUT,
                checkout = checkout,
                session = session,
                cryptoOptions = options,
                cryptoPayment = options?.payment, // a crypto payment already opened (screen reopened)
            )
        }
        follow(checkout.clientSecret)
    }

    /** 3a. Crypto, from anywhere: the exact amount, the address and the QR code. */
    fun payWithCrypto(currency: String, network: String) = launchAction {
        val clientSecret = requireNotNull(_state.value.checkout).clientSecret
        val payment = kemypay.payWithCrypto(clientSecret, CryptoPaymentParams(currency = currency, network = network))
        _state.update { it.copy(step = Step.CRYPTO_PAYMENT, cryptoPayment = payment) }
        follow(clientSecret)
    }

    /** 3b. Mobile money: the request goes to the customer's phone. Never retried automatically by the SDK. */
    fun payWithMobileMoney(country: String, operator: String, phone: String) = launchAction {
        val clientSecret = requireNotNull(_state.value.checkout).clientSecret
        kemypay.payWithMobileMoney(clientSecret, MobileMoneyPaymentParams(country, operator, phone))
        _state.update { it.copy(mobileMoneyPhone = phone) }
        follow(clientSecret)
    }

    /** No time for your own screens? The KemyPay hosted page, in a Custom Tab (launcher from the activity). */
    fun openHostedPage(launcher: KemyPayUrlLauncher) = launchAction {
        val checkout = requireNotNull(_state.value.checkout)
        kemypay.openHostedPage(url = checkout.url, clientSecret = checkout.clientSecret, launcher = launcher)
    }

    fun changeCrypto() = _state.update { it.copy(step = Step.CHECKOUT, error = null) }

    fun startAgain() {
        pollJob?.cancel()
        _state.value = CheckoutUiState(currency = _state.value.currency)
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    /** 4. Follow the session until it is paid; then ask YOUR server (it ships on the signed webhook). */
    private fun follow(clientSecret: String) {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            try {
                kemypay.pollSession(clientSecret).collect { session ->
                    _state.update { it.copy(session = session) }
                    when {
                        session.isPaid -> {
                            val order = _state.value.checkout?.order
                            val status = order?.let { runCatching { merchant.orderStatus(it) }.getOrNull() }
                            _state.update { it.copy(step = Step.PAID, orderStatus = status, mobileMoneyPhone = null) }
                        }
                        session.payment.status == PaymentAttemptStatus.FAILED ->
                            _state.update { it.copy(mobileMoneyPhone = null, error = session.payment.failureReason) }
                        session.isFinal ->
                            _state.update { it.copy(error = "This checkout is ${session.status.value}. Start again.") }
                    }
                }
            } catch (e: KemyPayException) {
                showError(e)
            }
        }
    }

    private fun launchAction(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, fieldErrors = emptyMap()) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: KemyPayException) {
                showError(e)
            } catch (e: MerchantApiException) {
                _state.update { it.copy(error = e.message) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /** Branch on the class or the stable `code`, never on the English message. */
    private fun showError(e: KemyPayException) {
        val message = when (e) {
            is PaymentSessionClosedException -> "This checkout can no longer be paid this way. Start again."
            is InvalidRequestException ->
                if (e.code == KemyPayErrorCode.VALIDATION_ERROR) "Please check the highlighted fields." else e.message
            is PermissionException -> "This payment method is not available right now."
            is ApiConnectionException -> "No connection. Check your network and try again."
            else -> "Something went wrong. Reference: ${e.requestId ?: e.code}"
        }
        _state.update { it.copy(error = message, fieldErrors = e.fieldErrors) }
    }
}
