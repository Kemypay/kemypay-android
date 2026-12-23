package com.kemypay

/**
 * Languages accepted by [KemyPayOptions.locale]: the 38 languages of the KemyPay payment pages. English first (the
 * default).
 */
public val KEMYPAY_LOCALES: List<String> = listOf(
    "en", "fr", "ar", "be", "bg", "bn", "cs", "da", "de", "el", "es", "et", "fi", "fil", "he", "hi", "hu", "id", "it",
    "ja", "ko", "lt", "lv", "nb", "nl", "pl", "pt", "ro", "ru", "sk", "sl", "sv", "sw", "th", "tr", "uk", "vi", "zh",
)

/**
 * `pt-BR` → `pt`, `FR` → `fr`, `fil` → `fil`, `zh_Hans_CN` → `zh`; null when the language is not one of
 * [KEMYPAY_LOCALES] (the API then answers in English).
 *
 * Pass `Locale.getDefault().toLanguageTag()` to follow the language of your app.
 */
public fun normalizeKemyPayLocale(value: String?): String? {
    if (value == null) return null
    val lower = value.trim().lowercase().replace('_', '-')
    if (lower in KEMYPAY_LOCALES) return lower
    val base = lower.substringBefore('-')
    return base.takeIf { it in KEMYPAY_LOCALES }
}
