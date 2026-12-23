package com.example.acmeshop.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.acmeshop.CheckoutUiState
import com.kemypay.CryptoPaymentStatus
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

@Composable
fun CryptoPaymentScreen(state: CheckoutUiState, onChangeCrypto: () -> Unit) {
    val payment = state.cryptoPayment ?: return
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    // The live status comes from pollSession: created → seen → paid.
    val live = state.session?.payment?.crypto?.status ?: payment.status

    var secondsLeft by remember(payment.paymentId) { mutableLongStateOf(secondsUntil(payment.expiresAt)) }
    LaunchedEffect(payment.paymentId) {
        while (secondsLeft > 0) {
            delay(1_000)
            secondsLeft = secondsUntil(payment.expiresAt)
        }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onChangeCrypto, enabled = live == CryptoPaymentStatus.CREATED) { Text("Change crypto") }
            Text("%d:%02d".format(secondsLeft / 60, secondsLeft % 60), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Gap(8)
        Text("Send exactly", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("${payment.amount} ${payment.currency}", style = MaterialTheme.typography.headlineMedium)
        Text("on ${payment.network}, network fee included", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Gap(20)
        Surface(shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
            QrCode(payment.payUri ?: payment.address, size = 220.dp, modifier = Modifier.padding(16.dp))
        }
        Gap(16)
        StatusChip(live)
        Gap(20)
        CopyField("Address", payment.address) { clipboard.setText(AnnotatedString(payment.address)) }
        payment.memo?.let { memo ->
            Gap(12)
            // REQUIRED on some networks (TON): a transfer without it cannot be matched.
            CopyField("Memo (required)", memo) { clipboard.setText(AnnotatedString(memo)) }
        }
        Gap(12)
        CopyField("Amount", payment.amount) { clipboard.setText(AnnotatedString(payment.amount)) }
        payment.payUri?.let { link ->
            Gap(20)
            OutlinedButton(
                onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                    } catch (_: ActivityNotFoundException) {
                        // No wallet app installed: the customer scans the QR code or copies the address.
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open in my wallet") }
        }
        Gap(16)
        Text(
            "Paying from an exchange? The amount received must be exact: exchanges often deduct a fee.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        state.error?.let { Gap(12); ErrorBanner(it) }
    }
}

@Composable
private fun StatusChip(status: CryptoPaymentStatus) {
    val text = when (status) {
        CryptoPaymentStatus.CREATED -> "Waiting for your transfer"
        CryptoPaymentStatus.SEEN, CryptoPaymentStatus.ACCEPTED -> "Transfer seen, confirming…"
        CryptoPaymentStatus.WRONG_AMOUNT_WAITING -> "Part received: send the rest"
        CryptoPaymentStatus.PAID, CryptoPaymentStatus.PAID_OVER -> "Paid"
        CryptoPaymentStatus.EXPIRED -> "Time is up"
        else -> status.value.replace('_', ' ')
    }
    AssistChip(onClick = {}, label = { Text(text) })
}

@Composable
private fun CopyField(label: String, value: String, onCopy: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = onCopy) { Text("Copy") }
        }
    }
}

private fun secondsUntil(instant: Instant): Long = Duration.between(Instant.now(), instant).seconds.coerceAtLeast(0)
