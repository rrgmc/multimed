package com.rangelreale.multimed.i18n

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import java.util.Locale

/**
 * The app's own language setting. Android 13+ keeps it as the system's per-app language
 * ([LocaleManager], also shown in the system's app settings), which applies to every part of the
 * app. Android 12 has no such setting: the choice is kept in shared preferences (read
 * synchronously, before any screen is drawn) and applied through [wrap] in `attachBaseContext` of
 * the application, the activities and the alarm service.
 */
object AppLocales {
    private const val PREFS = "app_language"
    private const val KEY_TAG = "tag"

    private val hasLocaleManager get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** The language chosen in the app (or in the system's app settings on Android 13+). */
    fun current(context: Context): AppLanguage = AppLanguage.fromTag(
        if (hasLocaleManager) {
            context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()
        } else {
            storedTag(context)
        },
    )

    /**
     * Switches the app to [language]. Android 13+ recreates the screens itself; on Android 12
     * the app's resources are updated in place and [activity] is recreated.
     */
    fun set(activity: Activity, language: AppLanguage) {
        if (hasLocaleManager) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                LocaleList.forLanguageTags(language.tag)
            return
        }
        prefs(activity).edit(commit = true) { putString(KEY_TAG, language.tag) }
        val app = activity.applicationContext
        val config = Configuration(app.resources.configuration)
        // SYSTEM: the phone's languages (the default Locale may still hold the old choice).
        config.setLocales(localesFor(language) ?: Resources.getSystem().configuration.locales)
        Locale.setDefault(config.locales[0])
        // The application context (notifications, receivers, the widget) was wrapped at start;
        // update its resources too so they switch without a restart.
        @Suppress("DEPRECATION")
        app.resources.updateConfiguration(config, app.resources.displayMetrics)
        activity.recreate()
    }

    /**
     * [base] in the language chosen in the app, for `attachBaseContext`. Android 13+ applies the
     * per-app language itself, so this returns [base] unchanged there, as it does when the app
     * follows the phone's language.
     */
    fun wrap(base: Context): Context {
        if (hasLocaleManager) return base
        val locales = localesFor(AppLanguage.fromTag(storedTag(base))) ?: return base
        Locale.setDefault(locales[0])
        val config = Configuration(base.resources.configuration)
        config.setLocales(locales)
        return base.createConfigurationContext(config)
    }

    /**
     * A choice stored on Android 12 moves to the system's per-app language once the phone is on
     * Android 13+ (unless one is already set there). Called at app start.
     */
    fun migrate(context: Context) {
        if (!hasLocaleManager) return
        val stored = storedTag(context)
        if (stored.isEmpty()) return
        val manager = context.getSystemService(LocaleManager::class.java)
        if (manager.applicationLocales.isEmpty) manager.applicationLocales = LocaleList.forLanguageTags(stored)
        prefs(context).edit { remove(KEY_TAG) }
    }

    private fun localesFor(language: AppLanguage): LocaleList? =
        if (language == AppLanguage.SYSTEM) null else LocaleList.forLanguageTags(language.tag)

    private fun storedTag(context: Context): String = prefs(context).getString(KEY_TAG, null).orEmpty()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
