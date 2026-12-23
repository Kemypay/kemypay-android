package com.kemypay.android

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import com.kemypay.KemyPayUrlLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

/**
 * Opens the KemyPay hosted payment page in a Custom Tab: the customer's browser, on top of your app, with its saved
 * passwords and wallets — never a WebView you control (the page stays trusted by the customer).
 *
 * ```kotlin
 * val kemypay = KemyPay(
 *     "pk_test_…",
 *     KemyPayOptions(urlLauncher = KemyPayCustomTabs.launcher(activity)),
 * )
 * kemypay.openHostedPage(clientSecret = clientSecret)
 * ```
 *
 * The SDK checks the URL before calling the launcher: only a KemyPay page of the session is ever opened. When no
 * browser supports Custom Tabs, the page opens in the default browser. When the customer comes back, your app
 * resumes: keep following the session with `pollSession` (it runs in your `viewModelScope`).
 */
public object KemyPayCustomTabs {

    /**
     * A [KemyPayUrlLauncher] that opens Custom Tabs from [context]. Pass an `Activity` (best: the tab opens on top of
     * it; it is held weakly, never leaked); with another context the tab opens in a new task.
     *
     * @param toolbarColor color of the tab toolbar (ARGB), for example your brand color; null for the browser default.
     * @param customize anything else on the builder (animations, share state…).
     */
    @JvmStatic
    @JvmOverloads
    public fun launcher(
        context: Context,
        toolbarColor: Int? = null,
        customize: (CustomTabsIntent.Builder) -> Unit = {},
    ): KemyPayUrlLauncher {
        // The activity is held weakly: a client kept in a ViewModel never leaks it. Once it is gone, the tab opens
        // from the application context, in a new task.
        val activity = (context as? Activity)?.let { WeakReference(it) }
        val application = context.applicationContext ?: context
        return KemyPayUrlLauncher { url ->
            withContext(Dispatchers.Main.immediate) {
                val current = activity?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
                open(current ?: application, url, toolbarColor, customize)
            }
        }
    }

    private fun open(
        context: Context,
        url: String,
        toolbarColor: Int?,
        customize: (CustomTabsIntent.Builder) -> Unit,
    ): Boolean {
        val uri = Uri.parse(url)
        val builder = CustomTabsIntent.Builder()
            .setShowTitle(true)
            .setUrlBarHidingEnabled(false)
        if (toolbarColor != null) {
            builder.setDefaultColorSchemeParams(CustomTabColorSchemeParams.Builder().setToolbarColor(toolbarColor).build())
        }
        customize(builder)
        val tab = builder.build()
        if (context !is Activity) tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            tab.launchUrl(context, uri)
            true
        } catch (_: ActivityNotFoundException) {
            // No browser at all on the device.
            false
        }
    }
}
