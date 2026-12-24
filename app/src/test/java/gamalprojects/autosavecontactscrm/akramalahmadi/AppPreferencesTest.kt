package gamalprojects.autosavecontactscrm.akramalahmadi

import gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.ExistingContactsNamingMode
import gamalprojects.autosavecontactscrm.akramalahmadi.presentation.AppLanguage
import gamalprojects.autosavecontactscrm.akramalahmadi.presentation.displaySourceLabel
import gamalprojects.autosavecontactscrm.akramalahmadi.presentation.localizedPlanTitle
import gamalprojects.autosavecontactscrm.akramalahmadi.presentation.trText
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.ActiveSubscriptionInfo
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.SubscriptionPlanTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPreferencesTest {

    @Test
    fun formatContactName_usesCustomPrefixes() {
        assertEquals("عميل 1", AppPreferences.formatContactName("عميل", 1))
        assertEquals("عميل جديد 12", AppPreferences.formatContactName("عميل جديد", 12))
        assertEquals("Client 7", AppPreferences.formatContactName("  Client  ", 7))
        assertEquals("New Client 25", AppPreferences.formatContactName("New Client", 25))
    }

    @Test
    fun formatContactName_fallsBackToDefaultWhenBlank() {
        assertEquals("عميل 5", AppPreferences.formatContactName("", 5))
        assertEquals("عميل 9", AppPreferences.formatContactName("   ", 9))
    }

    @Test
    fun matchesAppNamingFormat_detectsCompliantAndMismatchedNames() {
        assertTrue(AppPreferences.matchesAppNamingFormat("عميل 1", "عميل"))
        assertTrue(AppPreferences.matchesAppNamingFormat("  عميل   42  ", "عميل"))
        assertTrue(AppPreferences.matchesAppNamingFormat("Client 7", "Client"))
        assertTrue(AppPreferences.matchesAppNamingFormat("عميل جديد 10", "عميل جديد"))

        assertFalse(AppPreferences.matchesAppNamingFormat("أحمد علي", "عميل"))
        assertFalse(AppPreferences.matchesAppNamingFormat("Client 7", "عميل"))
        assertFalse(AppPreferences.matchesAppNamingFormat("عميل", "عميل"))
        assertFalse(AppPreferences.matchesAppNamingFormat("عميل1", "عميل"))
        assertFalse(AppPreferences.matchesAppNamingFormat("", "عميل"))
        assertFalse(AppPreferences.matchesAppNamingFormat(null, "عميل"))
    }

    @Test
    fun existingContactsNamingMode_defaultsToNewOnly_andParsesRenameMismatched() {
        assertEquals(ExistingContactsNamingMode.NEW_ONLY, ExistingContactsNamingMode.fromKey(null))
        assertEquals(ExistingContactsNamingMode.NEW_ONLY, ExistingContactsNamingMode.fromKey(""))
        assertEquals(ExistingContactsNamingMode.NEW_ONLY, ExistingContactsNamingMode.fromKey("new_only"))
        assertEquals(ExistingContactsNamingMode.RENAME_MISMATCHED, ExistingContactsNamingMode.fromKey("rename_mismatched"))
        assertEquals(ExistingContactsNamingMode.RENAME_MISMATCHED, ExistingContactsNamingMode.fromKey(" RENAME_MISMATCHED "))
    }

    @Test
    fun appLanguageFromCode_resolvesRtlAndLtr() {
        val english = AppLanguage.fromCode("en")
        assertEquals(AppLanguage.ENGLISH, english)
        assertFalse(english.isRtl)
        assertEquals("EN", english.shortCode)

        val arabic = AppLanguage.fromCode("ar")
        assertEquals(AppLanguage.ARABIC, arabic)
        assertTrue(arabic.isRtl)
        assertEquals("ع", arabic.shortCode)

        assertEquals(AppLanguage.ARABIC, AppLanguage.fromCode(null))
        assertEquals(AppLanguage.ARABIC, AppLanguage.fromCode("fr"))
    }

    @Test
    fun displaySourceLabel_translatesKnownSourcesInEnglish() {
        assertEquals("All", displaySourceLabel("الكل", AppLanguage.ENGLISH))
        assertEquals("WhatsApp", displaySourceLabel("واتساب", AppLanguage.ENGLISH))
        assertEquals("WhatsApp Business", displaySourceLabel("واتساب الأعمال", AppLanguage.ENGLISH))
        assertEquals("Incoming Call", displaySourceLabel("مكالمة واردة", AppLanguage.ENGLISH))
        assertEquals("SMS", displaySourceLabel("رسالة SMS", AppLanguage.ENGLISH))
        assertEquals("واتساب", displaySourceLabel("واتساب", AppLanguage.ARABIC))
    }

    @Test
    fun trText_returnsMatchingLanguageText() {
        assertEquals("Dark Mode", trText(AppLanguage.ENGLISH, "الوضع الليلي", "Dark Mode"))
        assertEquals("الوضع الليلي", trText(AppLanguage.ARABIC, "الوضع الليلي", "Dark Mode"))
    }

    @Test
    fun localizedPlanTitle_preservesCustomDashboardLabels() {
        val custom3Months = ActiveSubscriptionInfo(
            code = "VIP-3M",
            label = "باقة 3 أشهر الذهبية",
            planTier = SubscriptionPlanTier.TIMED,
            isLifetime = false,
            isSubscribed = true,
            isActive = true,
            isTrial = false,
            maxContacts = 300,
            usedContacts = 10,
            activatedAt = 1000L,
            expiresAt = 2000L,
            boundUserId = "u1",
            boundIpAddress = "1.1.1.1",
            deviceModel = "Pixel"
        )
        assertEquals("باقة 3 أشهر الذهبية", localizedPlanTitle(custom3Months, AppLanguage.ARABIC))
        assertEquals("باقة 3 أشهر الذهبية", localizedPlanTitle(custom3Months, AppLanguage.ENGLISH))

        val standard5M = custom3Months.copy(label = "باقة 5 أشهر", planTier = SubscriptionPlanTier.FIVE_MONTHS)
        assertEquals("باقة 5 أشهر", localizedPlanTitle(standard5M, AppLanguage.ARABIC))
        assertEquals("5-Month Plan", localizedPlanTitle(standard5M, AppLanguage.ENGLISH))
    }

    @Test
    fun deviceDefaultLanguage_matchesSystemLocale() {
        val original = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("ar-YE"))
            assertEquals(AppPreferences.LANG_AR, AppPreferences.getDeviceDefaultLanguageCode())
            assertEquals(AppLanguage.ARABIC, AppLanguage.systemDefault())

            java.util.Locale.setDefault(java.util.Locale.ENGLISH)
            assertEquals(AppPreferences.LANG_EN, AppPreferences.getDeviceDefaultLanguageCode())
            assertEquals(AppLanguage.ENGLISH, AppLanguage.systemDefault())

            java.util.Locale.setDefault(java.util.Locale.FRENCH)
            assertEquals(AppPreferences.LANG_EN, AppPreferences.getDeviceDefaultLanguageCode())
            assertEquals(AppLanguage.ENGLISH, AppLanguage.systemDefault())
        } finally {
            java.util.Locale.setDefault(original)
        }
    }
}
