package com.kemypay.android

import android.content.Context
import android.os.Build
import com.kemypay.KemyPay
import com.kemypay.KemyPayOptions
import java.util.Locale

/** Android defaults for a [KemyPay] client. */
public object KemyPayAndroid {

    /**
     * Creates a [KemyPay] client with Android defaults: the language of the app (country names, messages and the hosted
     * page follow it) and a Custom Tabs launcher for the hosted page. Anything set in [options] wins.
     *
     * ```kotlin
     * val kemypay = KemyPayAndroid.create(activity, "pk_test_…")
     * ```
     *
     * @throws com.kemypay.AuthenticationException `SECRET_KEY_IN_BROWSER` for any `sk_…` key.
     */
    @JvmStatic
    @JvmOverloads
    public fun create(context: Context, publishableKey: String, options: KemyPayOptions = KemyPayOptions()): KemyPay =
        KemyPay(
            publishableKey,
            options.copy(
                locale = options.locale ?: appLanguage(context),
                urlLauncher = options.urlLauncher ?: KemyPayCustomTabs.launcher(context),
            ),
        )

    /** BCP 47 tag of the app's current language, for example `fr-FR`. */
    @JvmStatic
    public fun appLanguage(context: Context): String {
        val configuration = context.resources.configuration
        val locale: Locale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            configuration.locales[0]
        } else {
            @Suppress("DEPRECATION")
            configuration.locale
        }
        return locale.toLanguageTag()
    }
}
