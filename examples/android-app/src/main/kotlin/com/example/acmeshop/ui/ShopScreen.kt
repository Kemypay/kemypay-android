package com.example.acmeshop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.acmeshop.CheckoutUiState

/** Display prices only: the real amount is set by your server (examples/server). */
private val prices = linkedMapOf("USD" to "9.00", "EUR" to "8.50", "XAF" to "5000")

@Composable
fun ShopScreen(state: CheckoutUiState, onCurrency: (String) -> Unit, onCheckout: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Text("Acme Shop", style = MaterialTheme.typography.titleLarge)
        Gap(20)
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.1f).clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(Color(0xFFE8EFFD), Color(0xFFF6F7F9)))),
            contentAlignment = Alignment.Center,
        ) {
            Text("T", fontSize = 120.sp, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f))
        }
        Gap(24)
        Text("Premium T-shirt", style = MaterialTheme.typography.headlineMedium)
        Gap(6)
        Text("Organic cotton, relaxed fit.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Gap(16)
        Text(displayAmount(prices.getValue(state.currency), state.currency), style = MaterialTheme.typography.titleLarge)
        Gap(20)
        Text("Pay in", style = MaterialTheme.typography.titleMedium)
        Gap(8)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            prices.keys.forEach { currency ->
                FilterChip(selected = currency == state.currency, onClick = { onCurrency(currency) }, label = { Text(currency) })
            }
        }
        Gap(6)
        Text(
            "Crypto from anywhere in the world, and mobile money where it is available.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Gap(28)
        state.error?.let { ErrorBanner(it); Gap(12) }
        PrimaryButton("Checkout", busy = state.busy, onClick = onCheckout)
    }
}

@Preview(widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun ShopPreview() = AcmeTheme { ShopScreen(CheckoutUiState(), {}, {}) }
