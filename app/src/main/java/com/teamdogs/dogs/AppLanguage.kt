package com.teamdogs.dogs

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import java.util.Locale

// Push messages can arrive before an activity exists.
class DogsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLanguage.load(this)
    }
}

internal object AppLanguage {
    private const val PREFERENCES = "display_preferences"
    private const val LANGUAGE = "selected_language"

    @Volatile
    var english = false
        private set

    val locale: Locale get() = if (english) Locale.ENGLISH else Locale.KOREAN

    fun hasSelection(context: Context): Boolean =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(LANGUAGE, null) in setOf("ko", "en")

    /**
     * Only a fresh start is asked to pick a language. Someone already signed in used DOGS before this setting
     * existed, so they keep Korean (saved now) and can switch in Settings.
     */
    fun needsPrompt(context: Context, signedIn: Boolean): Boolean {
        val saved = hasSelection(context)
        if (!saved && signedIn) select(context, useEnglish = false)
        return languagePromptNeeded(saved, signedIn)
    }

    fun load(context: Context) {
        english = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(LANGUAGE, "ko") == "en"
    }

    fun wrap(context: Context): Context {
        val config = Configuration(context.resources.configuration).apply { setLocale(AppLanguage.locale) }
        return context.createConfigurationContext(config)
    }

    fun select(context: Context, useEnglish: Boolean) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putString(LANGUAGE, if (useEnglish) "en" else "ko").apply()
        english = useEnglish
    }
}

/** The language screen appears only when nothing is saved and nobody is signed in yet. */
internal fun languagePromptNeeded(hasSelection: Boolean, signedIn: Boolean): Boolean = !hasSelection && !signedIn

// For formatters, model validation and notifications outside a Composition.
internal fun localized(korean: String, english: String): String =
    if (AppLanguage.english) english else korean
