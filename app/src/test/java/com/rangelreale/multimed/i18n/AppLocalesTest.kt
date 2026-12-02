package com.rangelreale.multimed.i18n

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.activity.ComponentActivity
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class AppLocalesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var savedDefault: Locale

    @Before
    fun saveDefault() {
        savedDefault = Locale.getDefault()
    }

    @After
    fun restoreDefault() {
        Locale.setDefault(savedDefault)
    }

    private fun prefs() = context.getSharedPreferences("app_language", Context.MODE_PRIVATE)

    @Test
    @Config(sdk = [31], qualifiers = "en-rUS")
    fun android12WrapsContextsInTheStoredLanguage() {
        assertEquals("Next", AppLocales.wrap(context).getString(R.string.tab_home))

        prefs().edit(commit = true) { putString("tag", "pt-BR") }

        assertEquals("Próximas", AppLocales.wrap(context).getString(R.string.tab_home))
        assertEquals(AppLanguage.PORTUGUESE_BRAZIL, AppLocales.current(context))
    }

    @Test
    @Config(sdk = [31], qualifiers = "en-rUS")
    fun android12SwitchesTheAppAndBackToThePhoneLanguage() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()

        AppLocales.set(activity, AppLanguage.PORTUGUESE_BRAZIL)
        assertEquals(AppLanguage.PORTUGUESE_BRAZIL, AppLocales.current(context))
        assertEquals("Próximas", context.getString(R.string.tab_home))

        AppLocales.set(activity, AppLanguage.SYSTEM)
        assertEquals(AppLanguage.SYSTEM, AppLocales.current(context))
        assertEquals("Next", context.getString(R.string.tab_home))
    }

    @Test
    @Config(sdk = [34])
    fun android13LeavesContextsToTheSystem() {
        prefs().edit(commit = true) { putString("tag", "pt-BR") }
        AppLocales.migrate(context)
        // The choice moved to the system's per-app language; the context is not wrapped.
        val manager = context.getSystemService(LocaleManager::class.java)
        assertEquals(LocaleList.forLanguageTags("pt-BR"), manager.applicationLocales)
        assertNull(prefs().getString("tag", null))
        assertEquals(AppLanguage.PORTUGUESE_BRAZIL, AppLocales.current(context))
        assertSame(context, AppLocales.wrap(context))
    }

    @Test
    @Config(sdk = [34])
    fun android13MigrationKeepsALanguageAlreadySetInTheSystem() {
        val manager = context.getSystemService(LocaleManager::class.java)
        manager.applicationLocales = LocaleList.forLanguageTags("en-US")
        prefs().edit(commit = true) { putString("tag", "pt-BR") }

        AppLocales.migrate(context)

        assertEquals(AppLanguage.ENGLISH, AppLocales.current(context))
        assertNull(prefs().getString("tag", null))
    }
}
