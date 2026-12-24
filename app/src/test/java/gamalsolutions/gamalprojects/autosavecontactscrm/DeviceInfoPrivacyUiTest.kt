package gamalsolutions.gamalprojects.autosavecontactscrm

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SubscriptionAuditLogEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.database.UserDeviceProfileEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.SubscriptionConstants
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionPlanTier
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.AppLanguage
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.LocalAppLanguage
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.SubscriptionDetailsScreen
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.SubscriptionGateScreen
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.SubscriptionStatusCard
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.SubscriptionViewModel
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ActiveSubscriptionInfo
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceInfoPrivacyUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun buildWhatsAppMessage_includesUserIdButExcludesDeviceModelAndInternalLabels() {
        val message = SubscriptionConstants.buildWhatsAppMessage(
            accountId = "owner@example.com",
            accountType = SubscriptionConstants.ACCOUNT_TYPE_EMAIL,
            oldUserId = "USR-OLD-DEVICE-123",
            newUserId = "USR-NEW-DEVICE-456",
            deviceModel = "Samsung Galaxy S24 Ultra",
            requestedAtMillis = 1_700_000_000_000L,
            remainingMinutes = 1440L
        )

        assertTrue(message.contains("owner@example.com"))
        assertTrue(message.contains("USR-NEW-DEVICE-456"))
        assertFalse(message.contains("USR-OLD-DEVICE-123"))
        assertFalse(message.contains("Samsung Galaxy S24 Ultra"))
        assertFalse(message.contains("الجهاز الجديد"))
        assertFalse(message.contains("المعرّف القديم"))
        assertFalse(message.contains("المعرّف الجديد"))
    }

    @Test
    fun subscriptionStatusCard_hidesDeviceAndUserId() {
        val info = ActiveSubscriptionInfo(
            code = "PRO-2026-TEST",
            label = "Pro Plan",
            planTier = SubscriptionPlanTier.TWELVE_MONTHS,
            isLifetime = false,
            isSubscribed = true,
            isActive = true,
            isTrial = false,
            maxContacts = 1000,
            usedContacts = 12,
            activatedAt = 1_700_000_000_000L,
            expiresAt = 1_800_000_000_000L,
            boundUserId = "USR-SECRET-DEVICE-999",
            boundIpAddress = "203.0.113.42",
            deviceModel = "Pixel 9 Pro"
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.ARABIC) {
                MaterialTheme {
                    SubscriptionStatusCard(info = info, nowMillis = 1_700_000_500_000L)
                }
            }
        }
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithText("USR-SECRET-DEVICE-999", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("معرف الجهاز", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Pixel 9 Pro", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("203.0.113.42", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun subscriptionGateScreen_hidesIdentityAndDeviceBindingCard() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = SubscriptionViewModel(app)
        ShadowLooper.idleMainLooper()

        composeRule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.ARABIC) {
                MaterialTheme {
                    SubscriptionGateScreen(
                        subscriptionViewModel = vm,
                        canNavigateBack = true,
                        onNavigateBack = {},
                        onUnlocked = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithText("بيانات التعريف ومنع التكرار", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("عنوان IP", substring = true).fetchSemanticsNodes().size)
        assertTrue(composeRule.onAllNodesWithText("معرف المستخدم", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeRule.onAllNodesWithText(vm.identitySnapshot.value.userId, substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun subscriptionDetailsScreen_hidesCurrentDeviceIdAndAuditDeviceMetadata() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = AppDatabase.getDatabase(app)
        db.userDeviceProfileDao().upsertProfile(
            UserDeviceProfileEntity(
                userId = "USR-INTERNAL-777",
                currentUserId = "USR-CURRENT-888",
                accountId = "USR-INTERNAL-777",
                accountType = SubscriptionConstants.ACCOUNT_TYPE_PENDING,
                androidId = "aid-secret-01",
                installUuid = "uuid-secret-01",
                deviceModel = "HiddenPhone X9",
                osVersion = "Android 16",
                activeCode = null,
                redeemedCodesHistory = "",
                firstSeenAt = 1_700_000_000_000L,
                lastSeenAt = 1_700_000_000_000L
            )
        )
        db.subscriptionAuditLogDao().insertLog(
            SubscriptionAuditLogEntity(
                codeEntered = "CODE-123",
                userId = "USR-INTERNAL-777",
                ipAddress = "198.51.100.77",
                deviceModel = "HiddenPhone X9",
                status = "REJECTED_BOUND_OTHER_USER",
                eventType = "RESTORE_FAILED",
                message = "رفض الكود لاختلاف boundUserId (المرتبط: USR-OLD-1، الحالي: USR-INTERNAL-777)"
            )
        )

        val vm = SubscriptionViewModel(app)
        val deadline = System.currentTimeMillis() + 5_000L
        while (vm.auditHistory.value.isEmpty() && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalAppLanguage provides AppLanguage.ARABIC) {
                MaterialTheme {
                    SubscriptionDetailsScreen(
                        subscriptionViewModel = vm,
                        onNavigateBack = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        assertTrue(composeRule.onAllNodesWithText(vm.identitySnapshot.value.userId, substring = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(0, composeRule.onAllNodesWithText("USR-INTERNAL-777", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("USR-CURRENT-888", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("HiddenPhone X9", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("currentUserId", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("198.51.100.77", substring = true).fetchSemanticsNodes().size)
    }
}
