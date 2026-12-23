package com.example.acmeshop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.acmeshop.CheckoutUiState

@Composable
fun PaidScreen(state: CheckoutUiState, onDone: () -> Unit) {
    val session = state.session ?: return
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(88.dp).background(Success.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
            Text("✓", color = Success, fontSize = 44.sp)
        }
        Gap(24)
        Text("Payment received", style = MaterialTheme.typography.headlineMedium)
        Gap(8)
        Text(
            "${displayAmount(session.amount, session.currency)} · ${session.description.orEmpty()}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Gap(16)
        // The app shows "paid"; your server ships only on the signed webhook (or a read with the secret key).
        Text(
            when (state.orderStatus) {
                "paid" -> "Order ${state.checkout?.order} confirmed by the shop. It ships today."
                null -> "The shop is confirming your order."
                else -> "Order status: ${state.orderStatus}"
            },
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Gap(32)
        PrimaryButton("Back to the shop", busy = false, onClick = onDone)
    }
}
