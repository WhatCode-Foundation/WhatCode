package com.whatcode.ui

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Per-app language selection. On Android 13+ this uses [LocaleManager] directly (so system App
 * Languages and activity recreation work natively). On Android 8–12 the tag is stored in
 * SharedPreferences and applied via [wrap] in `attachBaseContext`.
 */
object AppLocale {
    data class Language(val tag: String, val label: String)

    private const val PREFS = "locale"
    private const val KEY_TAG = "tag"

    /** Every language the app ships translations for. An empty tag follows the device language. */
    val ALL = listOf(
        Language("", "System default"),
        Language("en", "English"),
        Language("fr", "Français"),
    )

    fun current(context: Context): String {
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            if (locales == null || locales.isEmpty) return ""
            val tag = locales.get(0)?.language.orEmpty()
            return if (ALL.any { it.tag == tag }) tag else locales.toLanguageTags()
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TAG, "") ?: ""
    }

    fun set(context: Context, tag: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TAG, tag)
            .apply()
        if (Build.VERSION.SDK_INT >= 33) {
            val list = if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
            context.getSystemService(LocaleManager::class.java)?.applicationLocales = list
        } else {
            val locale = if (tag.isEmpty()) Locale.getDefault() else Locale.forLanguageTag(tag)
            val config = Configuration(context.resources.configuration)
            config.setLocale(locale)
            @Suppress("DEPRECATION")
            context.resources.updateConfiguration(config, context.resources.displayMetrics)
        }
    }

    /** Wraps [base] on Android 8–12 so the saved language applies before resources are read. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TAG, "") ?: ""
        if (tag.isEmpty()) return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
