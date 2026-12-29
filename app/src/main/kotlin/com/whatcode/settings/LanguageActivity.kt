package com.whatcode.settings

import android.os.Build
import com.whatcode.R
import com.whatcode.ui.AppLocale
import com.whatcode.ui.SettingsPage

/** Lets the user choose the app language from the shipped translations (or follow the system). */
class LanguageActivity : SettingsPage("Language") {

    override val pageTitle: String get() = getString(R.string.set_b_hub_language_title)

    private var localeAtCreate: String = ""

    override fun onPrepare() {
        localeAtCreate = AppLocale.current(this)
    }

    override fun onResume() {
        super.onResume()
        if (localeAtCreate != AppLocale.current(this)) {
            recreate()
        }
    }

    override fun render() {
        content.removeAllViews()
        val active = AppLocale.current(this)
        content.addView(sectionTitle(getString(R.string.lang_section)))
        content.addView(muted(getString(R.string.lang_note)).apply { setPadding(dp(4), 0, dp(4), dp(8)) })
        for (lang in AppLocale.ALL) {
            val label = if (lang.tag.isEmpty()) getString(R.string.lang_system_default) else lang.label
            val selected = active == lang.tag
            content.addView(
                choice(label, selected) {
                    if (active == lang.tag) return@choice
                    localeAtCreate = lang.tag
                    AppLocale.set(this, lang.tag)
                    // On Android 13+, LocaleManager automatically recreates the activity.
                    if (Build.VERSION.SDK_INT < 33) recreate()
                },
            )
        }
    }
}
