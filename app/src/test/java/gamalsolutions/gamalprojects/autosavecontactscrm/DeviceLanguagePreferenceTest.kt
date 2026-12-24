package gamalsolutions.gamalprojects.autosavecontactscrm

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceLanguagePreferenceTest {

    private lateinit var baseContext: Context

    @Before
    fun setup() {
        baseContext = ApplicationProvider.getApplicationContext()
        AppPreferences.clearLanguagePreference(baseContext)
        baseContext.applicationContext
            .getSharedPreferences("crm_app_preferences", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }

    private fun contextWithLocale(locale: Locale): Context {
        val config = Configuration(baseContext.resources.configuration).apply {
            setLocale(locale)
        }
        return baseContext.createConfigurationContext(config)
    }

    @Test
    fun getLanguageCode_followsDeviceLocaleUntilUserOverridesThenCanReset() {
        val arContext = contextWithLocale(Locale.forLanguageTag("ar"))
        val enContext = contextWithLocale(Locale.ENGLISH)

        assertFalse(AppPreferences.hasLanguagePreference(baseContext))
        assertEquals(AppPreferences.LANG_AR, AppPreferences.getLanguageCode(arContext))
        assertEquals(AppPreferences.LANG_EN, AppPreferences.getLanguageCode(enContext))
        assertEquals(AppLanguage.ARABIC, AppLanguage.systemDefault(arContext))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.systemDefault(enContext))
        assertEquals("Client", AppPreferences.getContactNamePrefix(enContext))
        assertEquals("عميل", AppPreferences.getContactNamePrefix(arContext))

        // Explicit manual override sticks regardless of device configuration locale
        AppPreferences.setLanguageCode(baseContext, AppPreferences.LANG_AR)
        assertTrue(AppPreferences.hasLanguagePreference(baseContext))
        assertEquals(AppPreferences.LANG_AR, AppPreferences.getLanguageCode(enContext))

        // Clearing preference reverts back to device locale
        val resolvedAfterReset = AppPreferences.clearLanguagePreference(enContext)
        assertFalse(AppPreferences.hasLanguagePreference(baseContext))
        assertEquals(AppPreferences.LANG_EN, resolvedAfterReset)
        assertEquals(AppPreferences.LANG_EN, AppPreferences.getLanguageCode(enContext))
    }
}
