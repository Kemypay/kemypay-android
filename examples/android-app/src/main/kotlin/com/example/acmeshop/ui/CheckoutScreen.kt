package com.example.acmeshop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.acmeshop.CheckoutUiState
import com.kemypay.CryptoNetwork
import com.kemypay.CryptoOption
import com.kemypay.MobileMoneyCountry

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckoutScreen(
    state: CheckoutUiState,
    onCrypto: (currency: String, network: String) -> Unit,
    onMobileMoney: (country: String, operator: String, phone: String) -> Unit,
    onHostedPage: () -> Unit,
    onBack: () -> Unit,
    onDismissError: () -> Unit,
) {
    val session = state.session ?: return
    // Crypto first (worldwide), then mobile money, only the methods your server allowed for this session.
    val tabs = buildList {
        if (session.acceptsCrypto) add("Crypto")
        if (session.acceptsMobileMoney && !session.mobileMoneyCountries.isNullOrEmpty()) add("Mobile money")
    }
    var tab by rememberSaveable { mutableStateOf(0) }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Cancel") }
        }
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(session.merchant.name, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(displayAmount(session.amount, session.currency), style = MaterialTheme.typography.headlineMedium)
            session.description?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Gap(16)
        if (tabs.size > 1) {
            PrimaryTabRow(selectedTabIndex = tab) {
                tabs.forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = { tab = index; onDismissError() }, text = { Text(title) })
                }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp)) {
            state.error?.let { ErrorBanner(it); Gap(16) }
            when (tabs.getOrNull(tab)) {
                "Crypto" -> CryptoChoice(state, onCrypto)
                "Mobile money" -> MobileMoneyForm(state, session.mobileMoneyCountries.orEmpty(), session.currency, onMobileMoney)
            }
            Gap(24)
            TextButton(onClick = onHostedPage, enabled = !state.busy, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Pay on the secure KemyPay page instead")
            }
        }
    }
}

@Composable
private fun CryptoChoice(state: CheckoutUiState, onCrypto: (String, String) -> Unit) {
    val options = state.cryptoOptions ?: return
    Text("Choose a crypto", style = MaterialTheme.typography.titleMedium)
    Text(
        "Pay from any wallet or exchange. ≈ ${options.amountUsd} USD",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
    Gap(12)
    // Every network and crypto open for this session: never a list written in the app.
    options.networks.forEach { network ->
        network.cryptos.forEach { crypto ->
            CryptoRow(network, crypto, enabled = !state.busy) { onCrypto(crypto.currency, network.network) }
            Gap(8)
        }
    }
}

@Composable
private fun CryptoRow(network: CryptoNetwork, crypto: CryptoOption, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${crypto.currency} · ${network.name}", style = MaterialTheme.typography.titleMedium)
                Text(crypto.name, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                "Network fee ${crypto.networkFee.trimEnd('0').trimEnd('.')} ${crypto.currency}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun MobileMoneyForm(
    state: CheckoutUiState,
    countries: List<MobileMoneyCountry>,
    currency: String,
    onPay: (String, String, String) -> Unit,
) {
    var countryCode by rememberSaveable { mutableStateOf(countries.first().code) }
    val country = countries.firstOrNull { it.code == countryCode } ?: countries.first()
    var operatorCode by rememberSaveable(countryCode) { mutableStateOf(country.operators.firstOrNull()?.code) }
    var phone by rememberSaveable { mutableStateOf("") }
    val operator = country.operators.firstOrNull { it.code == operatorCode }

    if (state.mobileMoneyPhone != null) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 16.dp))
                Column {
                    Text("Approve on your phone", style = MaterialTheme.typography.titleMedium)
                    Text("Enter your PIN on +${country.dialCode} ${state.mobileMoneyPhone} to confirm the payment.")
                }
            }
        }
        return
    }

    Text("Country", style = MaterialTheme.typography.titleMedium)
    Gap(8)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        countries.forEach { c -> FilterChip(selected = c.code == countryCode, onClick = { countryCode = c.code }, label = { Text(c.name) }) }
    }
    Gap(16)
    Text("Operator", style = MaterialTheme.typography.titleMedium)
    Gap(8)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        country.operators.forEach { o -> FilterChip(selected = o.code == operatorCode, onClick = { operatorCode = o.code }, label = { Text(o.name) }) }
    }
    Gap(16)
    val phoneError = state.fieldErrors["phone_number"]
    OutlinedTextField(
        value = phone,
        onValueChange = { value -> phone = value.filter { it.isDigit() } },
        label = { Text("Mobile money number") },
        prefix = { Text("+${country.dialCode} ") },
        isError = phoneError != null,
        supportingText = if (phoneError != null) { { Text(phoneError) } } else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    operator?.total?.let {
        Gap(8)
        LabelValue("You pay", displayAmount(it, currency))
    }
    Gap(20)
    PrimaryButton("Pay with ${operator?.name ?: "mobile money"}", busy = state.busy, enabled = phone.length >= 6 && operator != null) {
        onPay(country.code, operator!!.code, phone)
    }
}
