package com.example.acmeshop

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.acmeshop.ui.AcmeTheme
import com.example.acmeshop.ui.CheckoutScreen
import com.example.acmeshop.ui.CryptoPaymentScreen
import com.example.acmeshop.ui.PaidScreen
import com.example.acmeshop.ui.ShopScreen
import com.kemypay.android.KemyPayCustomTabs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val customTabs = KemyPayCustomTabs.launcher(this, toolbarColor = 0xFFFFFFFF.toInt())
        setContent {
            AcmeTheme {
                val model: CheckoutViewModel = viewModel()
                val state by model.state.collectAsState()
                BackHandler(enabled = state.step == Step.CRYPTO_PAYMENT) { model.changeCrypto() }
                BackHandler(enabled = state.step == Step.CHECKOUT) { model.startAgain() }
                when (state.step) {
                    Step.SHOP -> ShopScreen(state, onCurrency = model::selectCurrency, onCheckout = model::checkout)
                    Step.CHECKOUT -> CheckoutScreen(
                        state = state,
                        onCrypto = model::payWithCrypto,
                        onMobileMoney = model::payWithMobileMoney,
                        onHostedPage = { model.openHostedPage(customTabs) },
                        onBack = model::startAgain,
                        onDismissError = model::dismissError,
                    )
                    Step.CRYPTO_PAYMENT -> CryptoPaymentScreen(state, onChangeCrypto = model::changeCrypto)
                    Step.PAID -> PaidScreen(state, onDone = model::startAgain)
                }
            }
        }
    }
}
